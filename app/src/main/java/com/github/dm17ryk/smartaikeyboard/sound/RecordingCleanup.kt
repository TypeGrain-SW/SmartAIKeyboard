package com.github.dm17ryk.smartaikeyboard.sound

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** A sound found in a recording: samples [start] (inclusive) to [end] (exclusive). */
data class Cut(val start: Int, val end: Int) {
    val length: Int get() = end - start
}

/**
 * What the microphone recorded (#665): [pcm], and the sample at which the finger touched Stop ([stopAt]; null when
 * the recording ended without a tap, at its full length or as the screen closed).
 */
class Recording(val pcm: Pcm, val stopAt: Int? = null)

/** How long each of the user's own sounds may be (#542): a sound longer than [ms] is cut there; [WHOLE] keeps it. */
enum class LengthLimit(val ms: Int?) {
    SHORT(300), MEDIUM(600), LONG(1000), WHOLE(null);

    companion object {
        val DEFAULT = MEDIUM
    }
}

/**
 * Cleans a recording of the user's own key sounds and cuts it into separate sounds (#542), on the phone,
 * in plain Kotlin over mono samples in -1..1 at any rate:
 *
 * 1. [clean]: a high-pass at [HIGH_PASS_HZ] takes out rumble and handling noise a phone speaker cannot play
 *    anyway, then [noiseGate] lowers the steady noise (hiss, a fan) by spectral gating, with the quietest
 *    part of the recording as the noise's fingerprint.
 * 2. [findCuts]: the sounds are the stretches louder than the noise, apart from each other by a pause of at
 *    least [MIN_PAUSE_MS]. They are found on the high-passed recording before the gate (see [clean]), whose
 *    frames are about 10 ms long and could smear a sound's start by a few milliseconds. No pause: no cuts,
 *    and the caller offers [evenCuts] instead.
 * 3. [pieces]: each sound is taken out with [PRE_ROLL_MS] before it and [TAIL_MS] after it (its decay), with
 *    a short fade in and a [FADE_OUT_MS] fade out, cut to the [LengthLimit], and [level]led, so a soft tap
 *    and a hard one play about as loud.
 */
object RecordingCleanup {
    /** At most this much of a recording is used (the recorder stops there, a file is read that far). */
    const val MAX_SECONDS = 60
    /** At most this many sounds are kept: the most takes a pack may have of one kind. */
    const val MAX_PIECES = SoundPack.MAX_TAKES

    /** Below this, a phone speaker plays nothing anyway: what is there is rumble, wind and handling. */
    const val HIGH_PASS_HZ = 80.0

    /** The quietest share of the gate's frames is taken as the noise. */
    const val QUIET_SHARE = 0.1
    /** A frequency is kept where it is this much louder than the noise there... */
    const val GATE_OVER_NOISE_DB = 9.0
    /** ...and lowered to this share (-20 dB) where it is not: not to nothing, which sounds watery. */
    const val GATE_FLOOR = 0.1
    /** A kept frequency fades back to the floor over about this long, so a sound's decay is not chopped. */
    const val GATE_RELEASE_MS = 30.0
    /** The gate's frames are about this long (a power of two of samples). */
    private const val GATE_FRAME_MS = 20

    /** The level is followed in steps this long: cuts are this precise, and then refined to the sample. */
    const val BLOCK_MS = 1
    /** Sounds closer together than this are one sound (a key's two clacks); this much quiet is a pause. */
    const val MIN_PAUSE_MS = 80
    /** Anything shorter is a crackle, not a sound. */
    const val MIN_SOUND_MS = 2
    /** The noise's level is the level this share of the recording stays under. */
    const val NOISE_PERCENTILE = 0.2
    /** A sound is this much over the noise... */
    const val OVER_NOISE_DB = 12.0
    /** ...and at most this much under the loudest sound (a light tap still counts). */
    const val UNDER_PEAK_DB = 45.0
    /** With less between the loudest sound and the noise, nothing tells the sounds apart: no pause. */
    const val MIN_RANGE_DB = 15.0
    /** Sounds that fill more of the recording than this leave no pause between them. */
    const val MAX_FILLED = 0.9
    /** Quieter than this (about -80 dB) is silence. */
    private const val SILENCE = 1e-4f
    /**
     * No sound peaks under this (-60 dB, #683): a microphone's faintest noise is a few steps of 16-bit audio, and
     * where it also gives exact zeros the noise's level is 0, so without a floor those steps would be sounds.
     */
    private const val FAINTEST_SOUND = 1e-3f

    /** How long a stretch a place's loudness is measured over, when a quiet one is looked for. */
    private const val QUIET_WINDOW_MS = 4
    /** A sound cut by hand is at least this long (#702). */
    const val MIN_HAND_MS = 20

    /** Kept before each sound, so its start is never clipped. */
    const val PRE_ROLL_MS = 5
    /** Kept after a sound drops under the threshold: the end of its decay. */
    const val TAIL_MS = 20
    const val FADE_IN_MS = 1
    const val FADE_OUT_MS = 15

    /** Loudness is the loudest stretch this long (its RMS): a click's short body, not its silent tail. */
    const val LOUDNESS_WINDOW_MS = 10
    /** Every sound is brought to this loudness (RMS; about -14 dBFS)... */
    const val TARGET_LOUDNESS = 0.2f
    /** ...but never peaks over this... */
    const val MAX_PEAK = 0.95f
    /** ...nor is made more than this much louder (30 dB), which would only raise the noise. */
    const val MAX_BOOST = 31.6f

    /**
     * No sound is longer than this many samples, [LengthLimit.WHOLE] included: SoundPool plays at most about
     * 1 MB of a sound once decoded and silently cuts the rest, so a longer sound would play shorter when
     * saved than in the preview. The files are 16-bit mono, so 450,000 samples are 900 KB (9.4 s at 48 kHz),
     * a margin under the limit.
     */
    const val MAX_PIECE_SAMPLES = 450_000

    /** An even cut makes a sound about this long... */
    const val EVEN_PIECE_MS = 300
    const val MIN_EVEN_PIECES = 2
    const val MAX_EVEN_PIECES = 12

    /** The start of a recording left out (#665): the microphone clicks as it starts, and the finger leaves Record. */
    const val START_MS = 150
    /** Left out before the touch on Stop too: the finger is heard a little before the screen reports it. */
    const val STOP_LEAD_MS = 50
    /** With no sound found, a recording that never gets louder than this (-34 dBFS) has only the room's own noise. */
    const val NOTHING_PEAK = 0.02f

    /**
     * [x], a whole recording at [rate] already high-passed, without the taps that started and ended it (#665): its
     * first [START_MS], and what comes from [STOP_LEAD_MS] before the touch on Stop ([stopAt]) on. A sound that
     * began before that is kept, only its end is lost. After the high-pass, not before: its start on a raw signal
     * would be a click of its own.
     */
    fun withoutEdges(x: FloatArray, rate: Int, stopAt: Int?): FloatArray {
        val from = min(ms(START_MS, rate), x.size)
        val to = if (stopAt == null) x.size else (stopAt - ms(STOP_LEAD_MS, rate)).coerceIn(from, max(from, x.size))
        return x.copyOfRange(from, to)
    }

    /**
     * Whether nothing was played in the recording [x], in which [cuts] were found: no sound tells itself from the
     * noise, and it is never louder than [NOTHING_PEAK]. Quiet taps that do are sounds, whatever their level: a
     * microphone may be weak, and [level] raises them. A loud recording without a pause has a sound in it.
     */
    fun isEmpty(x: FloatArray, cuts: List<Cut>): Boolean = cuts.isEmpty() && peak(x, 0, x.size) < NOTHING_PEAK

    /** [pcm], at most [MAX_SECONDS] of it, high-passed: what the cuts are found on. */
    fun highPassed(pcm: Pcm): FloatArray {
        val x = pcm.samples.copyOf(min(pcm.samples.size, pcm.rate * MAX_SECONDS))
        return Biquad.highPass(HIGH_PASS_HZ, rate = pcm.rate).process(x)
    }

    /** The recording [pcm] cleaned: high-passed and noise-gated, at most [MAX_SECONDS] of it. */
    fun clean(pcm: Pcm): Pcm = Pcm(noiseGate(highPassed(pcm), pcm.rate), pcm.rate)

    /**
     * [x] with its steady noise lowered by spectral gating: in short overlapping frames, each frequency that
     * is not clearly over the noise's own level there (measured in the quietest [QUIET_SHARE] of the frames)
     * is turned down to [GATE_FLOOR]. Loud short sounds, clicks among them, pass whole.
     */
    fun noiseGate(x: FloatArray, rate: Int): FloatArray {
        val n = frameSize(rate)
        val hop = n / 4
        if (x.size < 2 * n) return x.copyOf()
        val window = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / n) }
        val bins = n / 2 + 1
        val starts = IntArray((x.size + n - 1) / hop) { -n + hop + it * hop }
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        fun spectrum(start: Int) {
            for (j in 0 until n) {
                val i = start + j
                re[j] = if (i in x.indices) x[i] * window[j] else 0.0
                im[j] = 0.0
            }
            Fft.transform(re, im)
        }
        // The noise: the average spectrum of the quietest whole frames.
        val inside = starts.indices.filter { starts[it] >= 0 && starts[it] + n <= x.size }
        val energy = DoubleArray(starts.size)
        for (f in inside) {
            var e = 0.0
            for (j in 0 until n) e += x[starts[f] + j].toDouble().let { it * it }
            energy[f] = e
        }
        val quiet = inside.sortedBy { energy[it] }.take(max(1, (inside.size * QUIET_SHARE).toInt()))
        val noise = DoubleArray(bins)
        for (f in quiet) {
            spectrum(starts[f])
            for (k in 0 until bins) noise[k] += hypot(re[k], im[k])
        }
        val over = 10.0.pow(GATE_OVER_NOISE_DB / 20)
        for (k in 0 until bins) noise[k] = noise[k] / quiet.size * over

        val release = exp(-hop / (rate * GATE_RELEASE_MS / 1000))
        val raw = DoubleArray(bins)
        val mask = DoubleArray(bins) { GATE_FLOOR }
        val out = FloatArray(x.size)
        for (start in starts) {
            spectrum(start)
            for (k in 0 until bins) raw[k] = if (hypot(re[k], im[k]) > noise[k]) 1.0 else GATE_FLOOR
            for (k in 0 until bins) {
                // Smoothed across neighbouring frequencies (a lone noise peak is not let through) and held
                // over time (a sound's decay fades out rather than stops).
                val near = (raw[max(0, k - 1)] + raw[k] + raw[min(bins - 1, k + 1)]) / 3
                mask[k] = max(max(near, GATE_FLOOR), mask[k] * release)
            }
            for (k in 0 until bins) {
                re[k] *= mask[k]
                im[k] *= mask[k]
                if (k in 1 until n - bins + 1) {
                    re[n - k] *= mask[k]
                    im[n - k] *= mask[k]
                }
            }
            Fft.transform(re, im, inverse = true)
            for (j in 0 until n) {
                val i = start + j
                if (i in x.indices) out[i] += (re[j] * window[j] / OVERLAP_GAIN).toFloat()
            }
        }
        return out
    }

    /**
     * What four Hann windows a quarter apart add up to, squared (once to take a frame out, once to put it
     * back): the frames cover every sample four times, so dividing by this gives the input back unchanged.
     */
    private const val OVERLAP_GAIN = 1.5

    /** The gate's frame for [rate]: a power of two of about [GATE_FRAME_MS] or under (512 at 48 kHz). */
    private fun frameSize(rate: Int): Int = Integer.highestOneBit(max(64, rate * GATE_FRAME_MS / 1000))

    /**
     * The sounds in [x] (a high-passed recording at [rate]), in order, at most [MAX_PIECES]; empty when no
     * pause tells them apart (nothing over the noise, too little between the noise and the loudest sound, or
     * sound nearly all the way through).
     */
    fun findCuts(x: FloatArray, rate: Int): List<Cut> = findAllCuts(x, rate).take(MAX_PIECES)

    /** As [findCuts], however many there are. */
    fun findAllCuts(x: FloatArray, rate: Int): List<Cut> {
        val block = max(1, rate * BLOCK_MS / 1000)
        val blocks = (x.size + block - 1) / block
        if (blocks == 0) return emptyList()
        val level = FloatArray(blocks) { b -> peak(x, b * block, min(x.size, (b + 1) * block)) }
        val sorted = level.sorted()
        val noise = sorted[(blocks * NOISE_PERCENTILE).toInt().coerceAtMost(blocks - 1)]
        val loudest = sorted.last()
        if (loudest <= FAINTEST_SOUND) return emptyList()
        if (noise > 0f && loudest / noise < db(MIN_RANGE_DB)) return emptyList()
        val threshold = maxOf(noise * db(OVER_NOISE_DB), loudest / db(UNDER_PEAK_DB), FAINTEST_SOUND)

        val pauseBlocks = MIN_PAUSE_MS / BLOCK_MS
        val cuts = mutableListOf<Cut>()
        var b = 0
        while (b < blocks) {
            if (level[b] <= threshold) {
                b++
                continue
            }
            val first = b
            var last = b
            while (b < blocks && b - last < pauseBlocks) {
                if (level[b] > threshold) last = b
                b++
            }
            // To the sample: the first and the last over the threshold.
            val start = (first * block until min(x.size, (first + 1) * block)).first { abs(x[it]) > threshold }
            val end = (min(x.size, (last + 1) * block) - 1 downTo last * block).first { abs(x[it]) > threshold } + 1
            if (end - start >= ms(MIN_SOUND_MS, rate)) cuts += Cut(start, end)
        }
        if (cuts.sumOf { it.length } > MAX_FILLED * x.size) return emptyList()
        return cuts
    }

    /**
     * The fallback when no pause was found: what is over the noise in [x], cut into [count] sounds of the
     * same length ([evenCount] by default).
     */
    fun evenCuts(x: FloatArray, rate: Int, count: Int = evenCount(x.size, rate)): List<Cut> {
        val loudest = peak(x, 0, x.size)
        if (loudest <= SILENCE || count < 1) return emptyList()
        val over = loudest / db(UNDER_PEAK_DB)
        val from = x.indexOfFirst { abs(it) > over }
        val to = x.indexOfLast { abs(it) > over } + 1
        val n = count.coerceAtMost(max(1, (to - from) / max(1, ms(MIN_SOUND_MS, rate))))
        return (0 until n).map { i -> Cut(from + (to - from) * i / n, from + (to - from) * (i + 1) / n) }
    }

    /** How many sounds an even cut of [size] samples at [rate] makes: one per [EVEN_PIECE_MS], within bounds. */
    fun evenCount(size: Int, rate: Int): Int =
        (size.toLong() * 1000 / rate / EVEN_PIECE_MS).toInt().coerceIn(MIN_EVEN_PIECES, MAX_EVEN_PIECES)

    /**
     * The sounds of [cuts] taken out of [x] (the cleaned recording at [rate]): each with its pre-roll and
     * tail (never reaching into the sound before or after it), cut to [limit], faded in and out, levelled.
     */
    fun pieces(x: FloatArray, rate: Int, cuts: List<Cut>, limit: LengthLimit): List<FloatArray> =
        extents(x.size, rate, cuts, limit).map { taken(x, rate, it) }

    /** What of a recording of [size] samples each of [cuts] takes: with its pre-roll and tail, cut to [limit]. */
    fun extents(size: Int, rate: Int, cuts: List<Cut>, limit: LengthLimit): List<Cut> =
        cuts.mapIndexed { i, cut ->
            val from = max(cut.start - ms(PRE_ROLL_MS, rate), if (i > 0) cuts[i - 1].end else 0).coerceAtLeast(0)
            var to = min(cut.end + ms(TAIL_MS, rate), if (i + 1 < cuts.size) cuts[i + 1].start else size).coerceAtMost(size)
            limit.ms?.let { to = min(to, from + ms(it, rate)) }
            to = min(to, from + MAX_PIECE_SAMPLES)
            Cut(from, max(from, to))
        }

    /** The sound [extent] of [x], faded in and out and levelled: as it is saved. */
    fun taken(x: FloatArray, rate: Int, extent: Cut): FloatArray = level(fade(x.copyOfRange(extent.start, extent.end), rate), rate)

    /**
     * A quieter place no further than [reach] from [at] in [x], to cut at without a click (#702): half as loud as [at]
     * at most, and there the sample nearest to nothing. [at] itself when it is as good as silent already, or no
     * louder than [hush]; null when there is none.
     */
    fun quietSpot(x: FloatArray, rate: Int, at: Int, reach: Int, hush: Float = 0f): Int? {
        val half = max(1, ms(QUIET_WINDOW_MS, rate) / 2)
        fun loud(i: Int) = rms(x, max(0, i - half), min(x.size, i + half))
        val here = loud(at)
        if (here <= max(FAINTEST_SOUND, hush)) return at
        var best = at
        var least = here
        val step = max(1, half / 2)
        var d = step
        while (d <= reach) {
            // The nearer one first, so of two as quiet the nearer is taken.
            for (i in intArrayOf(at - d, at + d)) {
                if (i < 0 || i > x.size) continue
                val l = loud(i)
                if (l < least) {
                    least = l
                    best = i
                }
            }
            d += step
        }
        if (least > here / 2) return null
        return (max(0, best - step)..min(x.size - 1, best + step)).minByOrNull { abs(x[it]) }
    }

    /** [p] with a [FADE_IN_MS] fade in and a [FADE_OUT_MS] fade out (each at most a quarter of it), in place. */
    fun fade(p: FloatArray, rate: Int): FloatArray {
        val fadeIn = min(ms(FADE_IN_MS, rate), p.size / 4)
        val fadeOut = min(ms(FADE_OUT_MS, rate), p.size / 4)
        for (i in 0 until fadeIn) p[i] *= i.toFloat() / fadeIn
        // A raised cosine: smooth into silence, with no corner to hear.
        for (i in 0 until fadeOut) p[p.size - 1 - i] *= (0.5 - 0.5 * cos(PI * i / fadeOut)).toFloat()
        return p
    }

    /**
     * [p] brought to [TARGET_LOUDNESS], in place: no louder than [MAX_BOOST] times, and turned down if its
     * peak would go over [MAX_PEAK]. Silence stays silent.
     */
    fun level(p: FloatArray, rate: Int): FloatArray {
        val loud = loudness(p, rate)
        if (loud <= SILENCE) return p
        var gain = min(TARGET_LOUDNESS / loud, MAX_BOOST)
        val top = peak(p, 0, p.size)
        if (top * gain > MAX_PEAK) gain = MAX_PEAK / top
        for (i in p.indices) p[i] *= gain
        return p
    }

    /** The RMS of the loudest [LOUDNESS_WINDOW_MS] of [p] (all of it, if it is shorter). */
    fun loudness(p: FloatArray, rate: Int): Float {
        if (p.isEmpty()) return 0f
        val window = min(p.size, max(1, ms(LOUDNESS_WINDOW_MS, rate)))
        var sum = 0.0
        for (i in 0 until window) sum += p[i].toDouble() * p[i]
        var best = sum
        for (i in window until p.size) {
            sum += p[i].toDouble() * p[i] - p[i - window].toDouble() * p[i - window]
            if (sum > best) best = sum
        }
        return sqrt(max(0.0, best) / window).toFloat()
    }

    /** The RMS of [p] from [from] to [to]. */
    fun rms(p: FloatArray, from: Int = 0, to: Int = p.size): Float {
        if (to <= from) return 0f
        var sum = 0.0
        for (i in from until to) sum += p[i].toDouble() * p[i]
        return sqrt(sum / (to - from)).toFloat()
    }

    private fun peak(x: FloatArray, from: Int, to: Int): Float {
        var p = 0f
        for (i in from until to) p = max(p, abs(x[i]))
        return p
    }

    private fun abs(v: Float): Float = kotlin.math.abs(v)

    private fun db(v: Double): Float = 10.0.pow(v / 20).toFloat()

    /** Milliseconds to samples at [rate]. */
    fun ms(v: Int, rate: Int): Int = (v.toLong() * rate / 1000).toInt()
}
