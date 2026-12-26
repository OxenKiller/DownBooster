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
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sqrt

enum class Kind(val label: Int) {
    BOOST(R.fraction.boost), EQUALIZER(R.fraction.equalizer), BASS(R.string.bass), SURROUND(R.string.surround)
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
    AUTO(R.string.automatic), LOUDNESS(R.string.loudness_enhancer), DYNAMICS(R.string.dynamics_processing),
    /** A plain boost is shared: LoudnessEnhancer catches sudden peaks, DynamicsProcessing does the rest. */
    BOTH(R.string.engine_both),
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
    private var holding: Holding? = null
    /** How many ranges we asked for, and how many the phone gave us: all or none. */
    private var askedRanges = 0
    private var gotRanges = 0
    /** How much we widen the sound ourselves, in percent. */
    private var wide = 0
    private var shape = Shape()
    /** See [Shape.easedDb]. */
    private var eased = 0f
    /** DynamicsProcessing doesn't work beside LoudnessEnhancer here. */
    private var toneRefused = false
    /** The phone can't boost with DynamicsProcessing, so automatic mode uses LoudnessEnhancer. */
    private var dynamicsRefused = false
    /** Takes over [fastDb] of a plain boost: unlike DynamicsProcessing, it reacts to every single peak. See [Engine.BOTH]. */
    private var fast: LoudnessEnhancer? = null
    private var fastDb = 0f
    private var fastRefused = false
    /** Repeats the last [apply]. */
    private var again = {}
    private var fineBands = emptyList<FineBand>()
    /** The frame length that [fineBands] are for. */
    private var frameMs = 0f
    /** What the phone was really given: the middle of each fine band in Hz, and its gain on the left and on the right. */
    val finalCurve get() = fineGains?.takeIf { active.values.any { it is DynamicsProcessing && it.enabled } }
        ?.let { (left, right) -> fineBands.mapIndexed { i, band -> Triple(sqrt(band.low * band.high), left[i], right[i]) }.distinctBy { it.first } }
    private var bassDb = 12
    private var hz = emptyList<Float>()
    private var speaker = true
    private var volume = Volume()

    /** Whether two effects share the boost now. */
    val shared get() = fastDb > 0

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

    /**
     * [bassDb] is how strong bass and sub-bass are at 100%. [hz] are the frequencies of the equalizer curve.
     * [speaker] is whether the phone's own speaker plays it.
     */
    fun apply(wanted: Sound, engine: Engine, bassDb: Int, hz: List<Float>, speaker: Boolean, volume: Volume) {
        again = { apply(wanted, engine, bassDb, hz, speaker, volume) }
        this.speaker = speaker
        this.volume = volume
        val sound = wanted.inUse
        this.bassDb = bassDb
        this.hz = hz
        wide = sound.surround
        shape = sound.shape
        eased = shape.easedDb(sound.boost)

        // What one of the two gives up goes first, so that it never gets louder than wanted in between.
        val part = if (engine == Engine.BOTH && !fastRefused && !dynamicsRefused && Holding.shareable(sound)) sound.boost * FAST_PART else 0f
        if (part < fastDb) hurry(part)
        fastDb = part
        // Always on, even at 0 dB, so an unsupported phone is noticed straight away.
        use(Kind.BOOST, true) { boost(sound, engine) }
        if (part > 0 && !(active[Kind.BOOST] is DynamicsProcessing && hurry(part))) { // Also after a pause, which switched it off.
            hurry(0f)
            use(Kind.BOOST, true) { boost(sound, engine) }
        }
        // DynamicsProcessing does the rest as well. Beside LoudnessEnhancer it gets an effect of its
        // own. That matters because Android silently suspends global Equalizer, BassBoost and
        // LoudnessEnhancer effects while a music player has effects of its own.
        val separate = active[Kind.BOOST] !is DynamicsProcessing
        val shaped = sound.eq.any { it != 0f } || sound.bass > 0 || sound.subBass > 0 || wide > 0 || sound.voices || sound.balance != 0 ||
            shape.audible != Shape() || eased > 0 || sound.layers.heard
        if (!toneRefused) use(Kind.EQUALIZER, separate && shaped) { useDynamics(sound.copy(boost = 0f), Kind.EQUALIZER) }
        if (problems[Kind.EQUALIZER] == Problem.FAILED) toneRefused = true
        // Android's own virtualizer adds an echo, which makes voices quiet and far away, and goes
        // silent while a player has effects of its own. So it is only for phones that refuse ours.
        use(Kind.SURROUND, toneRefused && separate && wide > 0 && AudioEffect.EFFECT_TYPE_VIRTUALIZER in types) { surround(wide) }
        if (!toneRefused) return drop(Kind.BASS)
        use(Kind.EQUALIZER, separate && (sound.eq.any { it != 0f } || sound.layers.heard)) { equalize(sound) }
        use(Kind.BASS, separate && sound.bass > 0) {
            val fx = active[Kind.BASS] as BassBoost? ?: BassBoost(0, session).also { keep(Kind.BASS, it) }
            fx.setStrength((sound.bass * 10 * bassDb / MAX_BASS_DB).toShort())
            check(fx.roundedStrength > 0) { "Strength ignored" }
        }
    }

    /** Turns everything off without forgetting it, to hear the original sound. */
    fun bypass(on: Boolean) {
        try {
            fast?.enabled = !on
        } catch (e: RuntimeException) {
            Log.w(TAG, "Can't pause the fast part", e)
        }
        active.values.forEach { it.enabled = !on }
    }

    /**
     * Switches the virtualizer on where Android would leave it out. Android allows it only on
     * outputs that it knows to be headphones, which many Bluetooth ones are not, and decides again
     * each time something starts to play. This only works once the effect is running.
     */
    @Suppress("DEPRECATION")
    fun wake() {
        val fx = active[Kind.SURROUND] as Virtualizer? ?: return
        try {
            if (!fx.enabled) return
            fx.forceVirtualizationMode(Virtualizer.VIRTUALIZATION_MODE_BINAURAL) ||
                fx.forceVirtualizationMode(Virtualizer.VIRTUALIZATION_MODE_TRANSAURAL)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Virtualizer mode refused", e)
        }
    }

    fun release() {
        hurry(0f)
        fastRefused = false // Whoever took it may be gone the next time.
        active.values.forEach { it.release() }
        active.clear()
        problems.clear()
    }

    /** Also forgets what the phone refused, so that everything is tried again. */
    fun forget() {
        release()
        toneRefused = false
        dynamicsRefused = false
        givenSetups = emptyMap()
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
        val loudness = engine == Engine.LOUDNESS || (engine != Engine.DYNAMICS && dynamicsRefused)
        if (if (loudness) current is DynamicsProcessing else current is LoudnessEnhancer) drop(Kind.BOOST)
        if (loudness) return boostWithLoudness(sound.boost)

        // Automatic prefers it: louder and clearer, and Android doesn't silence it beside a player's own effects.
        try {
            useDynamics(sound, Kind.BOOST)
        } catch (e: RuntimeException) {
            if (engine == Engine.DYNAMICS || active[Kind.BOOST].lostControl()) throw e
            Log.w(TAG, "DynamicsProcessing failed, trying LoudnessEnhancer", e)
            dynamicsRefused = true
            drop(Kind.BOOST)
            boostWithLoudness(sound.boost)
        }
    }

    /** Gives LoudnessEnhancer its part of the boost. False when the phone refuses, and then it is gone. */
    private fun hurry(db: Float): Boolean {
        fastDb = db
        if (db > 0) try {
            val fx = fast ?: LoudnessEnhancer(session).also { new ->
                fast = new
                new.setControlStatusListener { _, granted -> if (!granted && fast === new) handOver() }
            }
            val millibels = (db * 100).toInt()
            fx.setTargetGain(millibels)
            check(abs(fx.targetGain - millibels) < 1) { "Gain ignored" }
            enable(fx)
            return true
        } catch (e: RuntimeException) {
            Log.w(TAG, "No shared boost", e)
            fastRefused = true
            fastDb = 0f
        }
        fast?.release()
        fast = null
        return db == 0f
    }

    /** Another app took the fast part away, so the rest does it all. */
    private fun handOver() {
        val paused = active[Kind.BOOST]?.enabled == false
        fastRefused = true
        again()
        if (paused) bypass(true)
        onProblem()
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
        val hold = Holding.of(sound, speaker, volume, fastDb > 0)
        val gain = sound.boost - fastDb
        // The number of ranges is fixed for as long as the effect exists.
        if (active[kind] is DynamicsProcessing && hold.ranges.size != askedRanges) drop(kind)
        // There is never more than one, so its state isn't kept per kind.
        val fx = active[kind] as DynamicsProcessing? ?: newDynamics(sound, hold).also { keep(kind, it) }
        if (hold != holding) {
            if (gotRanges > 0) hold.ranges.forEachIndexed { i, range -> fx.setMbcBandAllChannelsTo(i, range.band(hold.on)) }
            fx.setLimiterAllChannelsTo(hold.limiter(frameMs))
            read = null
        }
        holding = hold
        fx.setInputGainAllChannelsTo(gain)
        check(abs(fx.getInputGainByChannelIndex(0) - gain) < 0.1f) { "Gain ignored" }

        val from = shapedFrom(sound)
        if (from == shapedFrom) return
        // Each band is a separate call to the audio server, so send only what changed.
        val gains = sides(sound)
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

    private fun shapedFrom(sound: Sound) = listOf(sound.copy(boost = 0f), wide, eased, bassDb, hz)

    /** What the running effect says about itself. */
    class Real(val frameMs: Float, val limiter: DynamicsProcessing.Limiter, val ranges: List<DynamicsProcessing.MbcBand>)

    private var read: Real? = null

    /** Null when it isn't running or the phone doesn't answer. */
    val real: Real?
        get() = read ?: try {
            active.values.firstNotNullOfOrNull { it as? DynamicsProcessing }?.let { fx ->
                Real(frameMs, fx.getLimiterByChannelIndex(0), List(gotRanges) { fx.getMbcBandByChannelIndex(0, it) }).also { read = it }
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Can't read the limiter", e)
            null
        }

    /** The gains of the fine bands on the left and on the right. */
    private fun sides(sound: Sound): List<List<Float>> {
        val ears = listOf(fineGains(sound, right = false), fineGains(sound, right = true))
        // Makes room for the strongest lift, so that the limiter has less to do. The same for both, to keep the balance.
        val room = if (sound.shape.headroom) maxOf(0f, ears.maxOf { it.max() }) else 0f
        return ears.mapIndexed { ear, gains ->
            val side = if (ear == 0) 1 else -1
            gains.mapIndexed { i, db -> db - room + leaning(side * widening(i)) + sound.sidesDb[ear] }
        }
    }

    private fun useFrames(ms: Float) {
        if (ms == frameMs) return
        fineBands = fineBands(ms)
        subScale = subScale()
        frameMs = ms
    }

    /**
     * Phones may change the setup without refusing it: a Pixel 10a turns 20 ms into 10 ms. So read
     * back what we really got, and ask for less if the equalizer or limiter didn't survive.
     *
     * It starts with everything set for [sound], as setting it again afterwards would take twice as long.
     */
    private fun newDynamics(sound: Sound, hold: Holding): DynamicsProcessing {
        val count = hold.ranges.size
        var failure: RuntimeException? = null
        val setups = FRAMES_MS.map { it to true } + FRAMES_MS.map { it to false }
        // What this phone gave us last time comes first.
        for ((frameMs, ranges) in (listOfNotNull(givenSetups[count]) + setups).distinct()) {
            useFrames(frameMs)
            val gains = sides(sound)
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, // the only one Android itself provides
                true, FINE_BANDS, // equalizer
                ranges, if (ranges) count else 0, // holds back each range by itself
                false, 0, // second equalizer unused
                true, // limiter
            ).setPreferredFrameDuration(frameMs).setInputGainAllChannelsTo(sound.boost - fastDb).setLimiterAllChannelsTo(hold.limiter(frameMs)).build()
            if (ranges) hold.ranges.forEachIndexed { i, range -> config.setMbcBandAllChannelsTo(i, range.band(hold.on)) }
            gains.forEachIndexed { channel, its ->
                its.forEachIndexed { i, gain -> config.setPreEqBandByChannelIndex(channel, i, DynamicsProcessing.EqBand(true, fineBands[i].cutoff, gain)) }
            }
            try {
                val fx = DynamicsProcessing(0, session, config)
                val real = fx.config
                Log.i(TAG, "DynamicsProcessing asked $frameMs ms, got ${real.preferredFrameDuration} ms, " +
                    "bands ${real.preEqBandCount}/${real.mbcBandCount}/${real.postEqBandCount}, " +
                    "in use ${real.isPreEqInUse}/${real.isMbcInUse}/${real.isPostEqInUse}, limiter ${real.isLimiterInUse}")
                if (real.isPreEqInUse && real.preEqBandCount == FINE_BANDS && real.isLimiterInUse &&
                    real.isMbcInUse == ranges && (!ranges || real.mbcBandCount == count) && !real.isPostEqInUse
                ) {
                    askedRanges = count
                    gotRanges = if (ranges) count else 0
                    read = null
                    givenSetups += count to (real.preferredFrameDuration to ranges)
                    val survived = real.preferredFrameDuration == frameMs && gains.withIndex().all { (channel, its) ->
                        its.withIndex().all { (i, gain) ->
                            val band = real.getPreEqBandByChannelIndex(channel, i)
                            abs(band.gain - gain) < 0.1f && abs(band.cutoffFrequency - fineBands[i].cutoff) < 1f
                        }
                    }
                    holding = hold.takeIf { survived } // The limiter depends on the frame length.
                    fineGains = gains.takeIf { survived }
                    shapedFrom = shapedFrom(sound).takeIf { survived }
                    useFrames(real.preferredFrameDuration)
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
            when {
                range > 0 -> WIDE_DB[range - 1] * wide / 100f * ((if (range <= VOICE_EDGES) shape.wideVoices else shape.wideHigh) / 100f) *
                    if (range % 2 == 0) 1 else -1
                // Only the upper part of the low notes, or drums would seem to stand on one side.
                fineBands[band].run { sqrt(low * high) } > WIDE_LOW_HZ -> WIDE_LOW_DB * wide / 100f * shape.wideLow / 100f
                else -> 0f
            }
        }

    /** The gain of one side that leans by [db]. Both sides together stay as loud as before, or treble would drown voices. */
    private fun leaning(db: Float) = db - 10 * log10((10f.pow(db / 10) + 10f.pow(-db / 10)) / 2)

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

    /** Strong bass hides voices from the ear. Lifts what makes them clear and thins out the mud, per dB of bass. */
    private fun clearing(hz: Float): Double {
        fun hump(middle: Float, octaves: Float) = exp(-(log2(hz / middle) / octaves).pow(2)).toDouble()
        return 0.12 * hump(3500f, 1.6f) - 0.12 * hump(280f, 0.8f)
    }

    /** The equalizer curve and the bass boosts together, averaged over each fine band. */
    private fun fineGains(sound: Sound, right: Boolean): List<Float> {
        return fineBands.map { band ->
            val at = band.points()
            val eq = sound.layers.curve(sound.eq, hz, at, right)
            at.indices.sumOf { i ->
                eq[i].toDouble() + sound.shape.gainAt(at[i], eased) + bassDb * sound.bass / 100f / (1 + (at[i] / sound.shape.bassHz).pow(4)) +
                    minOf(MAX_CLEARED_DB, bassDb * (sound.bass + sound.subBass) / 100f) * clearing(at[i])
            }.toFloat() / POINTS + bassDb * sound.subBass / 100f * subScale * subShape(band)
        }
    }

    private fun equalize(sound: Sound) {
        val fx = active[Kind.EQUALIZER] as Equalizer? ?: Equalizer(0, session).also { keep(Kind.EQUALIZER, it) }
        val phone = checkNotNull(bands) { "No equalizer" }
        check(fx.numberOfBands.toInt() == phone.hz.size) { "Band count changed" }
        // The phone's own equalizer may have fewer bands than the curve.
        val fitted = if (phone.hz == hz && !sound.layers.heard) sound.eq else sound.layers.both(sound.eq, hz, phone.hz).map { it.coerceIn(phone.minDb, phone.maxDb) }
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
        /** How much of a shared boost LoudnessEnhancer gets. More would press music flat, less would let peaks through. */
        const val FAST_PART = 2 / 3f
        private const val TAG = "OpenBooster"
        const val MAX_BASS_DB = 24
        /** Bass beyond this doesn't lift voices any further, or they would turn sharp. */
        private const val MAX_CLEARED_DB = 24f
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
        /** How many of them carry voices. */
        private const val VOICE_EDGES = 5
        private const val WIDE_LOW_HZ = 150f
        private const val WIDE_LOW_DB = 4f

        private val types by lazy {
            try {
                AudioEffect.queryEffects().map { it.type }.toSet()
            } catch (e: RuntimeException) {
                emptySet()
            }
        }

        /** Why this phone can't do an effect, as a text to show, or null when it can. */
        fun missing(kind: Kind): Int? = when {
            kind == Kind.EQUALIZER -> R.fraction.eq_missing.takeIf { bands == null }
            AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING in types -> null // It can do them all.
            kind == Kind.SURROUND && AudioEffect.EFFECT_TYPE_VIRTUALIZER !in types -> R.string.no_surround
            kind == Kind.BASS && AudioEffect.EFFECT_TYPE_BASS_BOOST !in types -> R.string.no_bass
            else -> null
        }

        val canClearVoices get() = AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING in types

        /** Sub-bass has no effect of its own in Android. */
        fun subBassMissing() = R.string.no_sub_bass.takeIf { AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING !in types }

        /** Longer frames separate low notes better but delay the sound more. */
        private val FRAMES_MS = listOf(20f, 10f, 5f)
        private const val FINE_BANDS = 31
        /** The frame length this phone really uses, and whether it has the separate ranges, for each number of them. */
        @Volatile private var givenSetups = emptyMap<Int, Pair<Float, Boolean>>()
        /** The phone boosts, but can't react to the loudness of each range. */
        val refusesRanges get() = givenSetups.values.any { !it.second }
        /** The same for a report, or null. */
        val setup get() = givenSetups.entries.joinToString { (count, it) -> "${it.first} ms, $count ranges: ${it.second}" }.ifEmpty { null }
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
