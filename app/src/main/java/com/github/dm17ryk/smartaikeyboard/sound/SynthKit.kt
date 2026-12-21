package com.github.dm17ryk.smartaikeyboard.sound

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

// More building blocks for the sounds of #529's second phase (MaterialSounds, FunSounds): the parts the
// owner's demos were made of (sound_demo.py: noise in a band, decaying sines, glides, 8-bit steps), on
// float samples at SAMPLE_RATE. Each takes its randomness from a Dsp, so a seed always gives the same samples.

/** White noise, [lengthMs] long. */
internal fun Dsp.noise(lengthMs: Double): FloatArray =
    FloatArray(Dsp.ms(lengthMs).coerceAtLeast(1)) { between(-1.0, 1.0).toFloat() }

/** Keeps [x]'s band from [lo] to [hi] Hz, in place: two high-passes and two low-passes, a gentle band. */
internal fun band(x: FloatArray, lo: Double, hi: Double): FloatArray {
    repeat(2) { Biquad.highPass(lo).process(x) }
    repeat(2) { Biquad.lowPass(hi).process(x) }
    return x
}

/**
 * Shapes [x] in place: a straight rise over [attackMs], then a fall with time constant [decayMs]; [power]
 * above 1 falls faster, below 1 slower.
 */
internal fun envelope(x: FloatArray, attackMs: Double, decayMs: Double, power: Double = 1.0): FloatArray {
    val rise = Dsp.ms(attackMs).coerceAtLeast(1)
    val tau = decayMs / 1000 * SAMPLE_RATE / power
    for (i in x.indices) x[i] *= ((if (i < rise) i.toDouble() / rise else 1.0) * exp(-i / tau)).toFloat()
    return x
}

/**
 * Sines dying away together ([Mode]: frequency, loudness, ringing time), each tuned up to [detune] off and
 * started at its own phase, for [lengthMs]; it starts and ends without a click.
 */
internal fun Dsp.ring(parts: List<Mode>, lengthMs: Double, detune: Double = 0.02): FloatArray {
    val n = Dsp.ms(lengthMs)
    val out = FloatArray(n)
    for (m in parts) {
        val w = 2 * PI * min(vary(m.hz, detune), SAMPLE_RATE * 0.45) / SAMPLE_RATE
        val phase = between(0.0, 2 * PI)
        val tau = m.decayMs / 1000 * SAMPLE_RATE
        for (i in 0 until n) out[i] += (m.amp * exp(-i / tau) * sin(w * i + phase)).toFloat()
    }
    return edges(out)
}

/**
 * A tone gliding from [fromHz] to [toHz] over [lengthMs] (along (t / length) ^ [curve]): a sine, or with
 * [square] the hollow square wave of old game consoles.
 */
internal fun sweep(lengthMs: Double, fromHz: Double, toHz: Double, square: Boolean = false, curve: Double = 1.0): FloatArray {
    val n = Dsp.ms(lengthMs).coerceAtLeast(1)
    var phase = 0.0
    return FloatArray(n) { i ->
        phase += 2 * PI * (fromHz + (toHz - fromHz) * (i.toDouble() / n).pow(curve)) / SAMPLE_RATE
        val s = sin(phase)
        (if (square) sign(s) else s).toFloat()
    }
}

/** 8-bit steps, in place: each run of [hold] samples keeps its first, rounded to [steps] levels a side. */
internal fun bitcrush(x: FloatArray, steps: Int = 12, hold: Int = 7): FloatArray {
    for (start in x.indices step hold) {
        val v = (x[start] * steps).roundToInt().toFloat() / steps
        for (i in start until min(x.size, start + hold)) x[i] = v
    }
    return x
}

/** [x] brought to a peak of [gain], to start [atMs] into the sound. */
internal fun part(x: FloatArray, gain: Double = 1.0, atMs: Double = 0.0): Layer {
    Dsp.normalize(x, gain.toFloat())
    return Layer(Dsp.ms(atMs), x)
}

/** The [layers] added into one run of samples, from the start of the first. */
internal fun sum(layers: List<Layer>): FloatArray {
    val out = FloatArray(layers.maxOf { it.end })
    for (l in layers) for (i in l.samples.indices) out[l.start + i] += l.samples[i]
    return out
}

/** A 0.2 ms rise and a [FADE_MS] fall, in place, so a part never starts or stops with a step. */
private fun edges(x: FloatArray): FloatArray {
    val rise = min(x.size, RISE_SAMPLES)
    for (i in 0 until rise) x[i] *= i.toFloat() / rise
    val fall = min(x.size, Dsp.ms(FADE_MS))
    for (i in 0 until fall) x[x.size - 1 - i] *= i.toFloat() / fall
    return x
}

private const val RISE_SAMPLES = SAMPLE_RATE / 5000
private const val FADE_MS = 8.0
