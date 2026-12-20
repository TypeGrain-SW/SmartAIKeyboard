package com.github.dm17ryk.smartaikeyboard.sound

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

// The building blocks of the key sounds (#20): noise bursts, filters, ringing body modes, a bell and a
// ratchet. Pure math on float samples at SAMPLE_RATE, so it runs in unit tests.

/** The rate of every key sound: the usual output rate of phone audio, so nothing is resampled on the way. */
const val SAMPLE_RATE = 48_000

/** A ringing part of a key or a case: a sine at [hz] starting at [amp] that dies away with time constant [decayMs]. */
data class Mode(val hz: Double, val amp: Double, val decayMs: Double)

/**
 * One impact inside a key sound, [atMs] after it starts: a burst of noise ([noise] of the mix, the rest
 * is the [modes]) that dies away in [noiseDecayMs], shaped by a band-pass at [noiseHz] of quality [noiseQ],
 * and the [modes] it sets ringing.
 */
data class Hit(
    val atMs: Double,
    val gain: Double,
    val noise: Double,
    val noiseDecayMs: Double,
    val noiseHz: Double,
    val noiseQ: Double = 0.9,
    val modes: List<Mode> = emptyList(),
)

/** Samples that start [start] samples into a sound. */
class Layer(val start: Int, val samples: FloatArray) {
    val end: Int get() = start + samples.size
}

/** A second-order filter (the "biquad" of the Audio EQ Cookbook). */
class Biquad private constructor(
    private val b0: Double, private val b1: Double, private val b2: Double,
    private val a1: Double, private val a2: Double,
) {
    /** Filters [x] in place. */
    fun process(x: FloatArray): FloatArray {
        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        for (i in x.indices) {
            val x0 = x[i].toDouble()
            val y0 = b0 * x0 + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x0; y2 = y1; y1 = y0
            x[i] = y0.toFloat()
        }
        return x
    }

    companion object {
        private fun make(hz: Double, q: Double, rate: Int = SAMPLE_RATE, coefficients: (cw: Double, alpha: Double) -> DoubleArray): Biquad {
            val w = 2 * PI * hz.coerceIn(20.0, rate * 0.45) / rate
            // b0, b1, b2, a0, a1, a2
            val c = coefficients(cos(w), sin(w) / (2 * q))
            return Biquad(c[0] / c[3], c[1] / c[3], c[2] / c[3], c[4] / c[3], c[5] / c[3])
        }

        /** Passes a band around [hz]; its peak gain is 1. */
        fun bandPass(hz: Double, q: Double) = make(hz, q) { cw, a -> doubleArrayOf(a, 0.0, -a, 1 + a, -2 * cw, 1 - a) }

        fun lowPass(hz: Double, q: Double = 0.707) = make(hz, q) { cw, a ->
            doubleArrayOf((1 - cw) / 2, 1 - cw, (1 - cw) / 2, 1 + a, -2 * cw, 1 - a)
        }

        /** Takes out what is below [hz], for sound at [rate] samples a second (the key sounds' own by default). */
        fun highPass(hz: Double, q: Double = 0.707, rate: Int = SAMPLE_RATE) = make(hz, q, rate) { cw, a ->
            doubleArrayOf((1 + cw) / 2, -(1 + cw), (1 + cw) / 2, 1 + a, -2 * cw, 1 - a)
        }
    }
}

/** Sound blocks, each made with its own [random], so the same seed always gives the same samples. */
class Dsp(private val random: Random) {

    /** A number from [lo] to [hi]. */
    fun between(lo: Double, hi: Double): Double = lo + random.nextDouble() * (hi - lo)

    /** [v] changed by up to [spread] (0.1 = plus or minus 10%). */
    fun vary(v: Double, spread: Double): Double = v * between(1 - spread, 1 + spread)

    /**
     * [hit], with its pitch scaled by [pitch] and its ringing stretched by [decay]. The noise and the
     * modes are each brought to a peak of 1 before they are mixed, so a recipe reads as the share of each.
     */
    fun hit(hit: Hit, pitch: Double = 1.0, decay: Double = 1.0): Layer {
        val start = ms(hit.atMs)
        val noise = if (hit.noise > 0) normalized(noiseBurst(hit.noiseDecayMs * decay, hit.noiseHz * pitch, hit.noiseQ)) else FloatArray(0)
        val modes = if (hit.modes.isNotEmpty() && hit.noise < 1) normalized(modes(hit.modes, pitch, decay)) else FloatArray(0)
        val out = FloatArray(max(noise.size, modes.size))
        for (i in noise.indices) out[i] += (noise[i] * hit.noise * hit.gain).toFloat()
        for (i in modes.indices) out[i] += (modes[i] * (1 - hit.noise) * hit.gain).toFloat()
        return Layer(start, out)
    }

    /** White noise dying away with time constant [decayMs], through a band-pass at [hz]. */
    fun noiseBurst(decayMs: Double, hz: Double, q: Double): FloatArray {
        val n = ms(decayMs * TAIL).coerceAtLeast(ATTACK_SAMPLES + 1)
        val tau = decayMs / 1000 * SAMPLE_RATE
        val out = FloatArray(n) { i -> ((random.nextDouble() * 2 - 1) * exp(-i / tau) * attack(i)).toFloat() }
        return Biquad.bandPass(hz, q).process(out)
    }

    /** The [modes] ringing together, each tuned a little off at random like a real part. */
    fun modes(modes: List<Mode>, pitch: Double, decay: Double): FloatArray {
        val n = ms(modes.maxOf { it.decayMs } * decay * TAIL)
        val out = FloatArray(n)
        for (m in modes) {
            val w = 2 * PI * min(vary(m.hz, DETUNE) * pitch, SAMPLE_RATE * 0.45) / SAMPLE_RATE
            val tau = m.decayMs * decay / 1000 * SAMPLE_RATE
            val len = min(n, (tau * TAIL).toInt())
            for (i in 0 until len) out[i] += (m.amp * exp(-i / tau) * sin(w * i) * attack(i)).toFloat()
        }
        return out
    }

    /**
     * A water bubble: a sine gliding from [fromHz] to [toHz] over [glideMs] (a bubble rising to the top
     * sings higher as it shrinks), dying away in [decayMs], with a tiny pop as it starts.
     */
    fun bubble(atMs: Double, gain: Double, fromHz: Double, toHz: Double, glideMs: Double, decayMs: Double): Layer {
        val n = ms(glideMs + decayMs * TAIL)
        val tau = decayMs / 1000 * SAMPLE_RATE
        val glide = ms(glideMs).coerceAtLeast(1)
        val out = FloatArray(n)
        var phase = 0.0
        val soft = ms(BUBBLE_ATTACK_MS)
        for (i in 0 until n) {
            val p = min(1.0, i.toDouble() / glide)
            val hz = fromHz * (toHz / fromHz).pow(p)
            phase += 2 * PI * hz / SAMPLE_RATE
            val env = exp(-i / tau) * (if (i < soft) sin(PI / 2 * i / soft) else 1.0)
            out[i] = ((sin(phase) + 0.12 * sin(2 * phase)) * env).toFloat()
        }
        val pop = noiseBurst(0.5, fromHz * 4, 1.2)
        val popPeak = peak(pop).takeIf { it > 0 } ?: 1f
        for (i in pop.indices) out[i] += 0.25f * pop[i] / popPeak
        normalize(out, 1f)
        for (i in out.indices) out[i] *= gain.toFloat()
        return Layer(ms(atMs), out)
    }

    /**
     * A small dome bell, like the one that warns of the end of a line: partials that do not sit on a
     * harmonic series, each a pair of sines a little apart so they beat, plus the strike of the hammer.
     */
    fun bell(atMs: Double, gain: Double, hz: Double): Layer {
        val longest = BELL.maxOf { it.decayMs }
        val n = ms(longest * BELL_TAIL)
        val out = FloatArray(n)
        val base = vary(hz, 0.01)
        for (p in BELL) {
            val tau = p.decayMs / 1000 * SAMPLE_RATE
            for (side in listOf(-1, 1)) {
                val w = 2 * PI * (base * p.hz + side * BELL_BEAT_HZ / 2) / SAMPLE_RATE
                for (i in 0 until n) out[i] += (p.amp / 2 * exp(-i / tau) * sin(w * i) * attack(i)).toFloat()
            }
        }
        val strike = normalized(noiseBurst(0.6, 6000.0, 1.0))
        for (i in strike.indices) out[i] += 0.3f * strike[i]
        // Damp the last part smoothly instead of cutting a ringing bell off.
        val fadeFrom = (n * (1 - BELL_FADE)).toInt()
        for (i in fadeFrom until n) out[i] *= (n - i).toFloat() / (n - fadeFrom)
        normalize(out, 1f)
        for (i in out.indices) out[i] *= gain.toFloat()
        return Layer(ms(atMs), out)
    }

    /**
     * A carriage running back on its rail from [fromMs] to [toMs]: ratchet clicks that come faster as it
     * speeds up and slower as it ends, over the hiss of the slide.
     */
    fun ratchet(fromMs: Double, toMs: Double, gain: Double): List<Layer> {
        val layers = mutableListOf<Layer>()
        var t = fromMs
        while (t < toMs) {
            val p = (t - fromMs) / (toMs - fromMs)
            val click = Hit(
                t, gain * between(0.75, 1.1), noise = 0.8, noiseDecayMs = 0.7, noiseHz = vary(3800.0, 0.12), noiseQ = 1.4,
                modes = listOf(Mode(vary(2900.0, 0.05), 1.0, 5.0)),
            )
            layers += hit(click)
            // Fastest in the middle of the run; 9 to 20 ms between teeth.
            t += vary(RATCHET_SLOW_MS - (RATCHET_SLOW_MS - RATCHET_FAST_MS) * sin(PI * p), 0.15)
        }
        val slideLen = ms(toMs - fromMs)
        val slide = FloatArray(slideLen) { i -> ((random.nextDouble() * 2 - 1) * sin(PI * i / slideLen)).toFloat() }
        Biquad.bandPass(1100.0, 0.6).process(slide)
        normalize(slide, (gain * SLIDE_SHARE).toFloat())
        layers += Layer(ms(fromMs), slide)
        return layers
    }

    private fun attack(i: Int): Double = if (i < ATTACK_SAMPLES) i.toDouble() / ATTACK_SAMPLES else 1.0

    private fun normalized(x: FloatArray): FloatArray = x.also { normalize(it, 1f) }

    companion object {
        /** Sounds run for this many time constants: by then they are 50 dB down. */
        const val TAIL = 6.0
        private const val BELL_TAIL = 3.0
        /** The share of the bell at its end that fades out. */
        private const val BELL_FADE = 0.4
        /** A 0.2 ms rise, so nothing starts with a step. */
        private const val ATTACK_SAMPLES = SAMPLE_RATE / 5000
        private const val BUBBLE_ATTACK_MS = 1.5
        /** How far a mode may sit from its recipe: plus or minus 1.5%. */
        private const val DETUNE = 0.015
        private const val BELL_BEAT_HZ = 1.4
        /** The bell's partials: frequency ratio, loudness and ringing time. */
        private val BELL = listOf(Mode(1.0, 1.0, 550.0), Mode(2.32, 0.5, 300.0), Mode(4.25, 0.28, 160.0), Mode(6.63, 0.12, 90.0))
        private const val RATCHET_SLOW_MS = 20.0
        private const val RATCHET_FAST_MS = 9.0
        private const val SLIDE_SHARE = 0.35

        /** Milliseconds to samples. */
        fun ms(v: Double): Int = (v / 1000 * SAMPLE_RATE).toInt()

        fun peak(x: FloatArray): Float = x.maxOfOrNull { abs(it) } ?: 0f

        /** Scales [x] in place to a peak of [to]; silence stays silent. */
        fun normalize(x: FloatArray, to: Float) {
            val p = peak(x)
            if (p <= 0f) return
            val k = to / p
            for (i in x.indices) x[i] *= k
        }

        /** Adds the [layers] into one sound, fades its last few milliseconds and brings its peak to [peak]. */
        fun mix(layers: List<Layer>, peak: Float): FloatArray {
            val out = FloatArray(layers.maxOf { it.end })
            for (l in layers) for (i in l.samples.indices) out[l.start + i] += l.samples[i]
            Biquad.highPass(HIGH_PASS_HZ).process(out) // no rumble a phone speaker cannot play
            val fade = min(out.size, ms(FADE_MS))
            for (i in 0 until fade) out[out.size - 1 - i] *= i.toFloat() / fade
            normalize(out, peak)
            return out
        }

        private const val HIGH_PASS_HZ = 70.0
        private const val FADE_MS = 4.0
    }
}
