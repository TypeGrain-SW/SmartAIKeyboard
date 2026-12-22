package com.github.dm17ryk.smartaikeyboard.sound

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** Made-up recordings for the tests of the user's own sounds (#542): tone bursts, clicks and noise, at 48 kHz. */
internal object OwnSoundSignals {
    const val RATE = 48_000

    fun ms(v: Int): Int = v * RATE / 1000

    /** [seconds] of white noise at an RMS of [rms] (a phone's hiss), the same for the same [seed]. */
    fun noise(seconds: Double, rms: Float, seed: Long = 7): FloatArray {
        val r = java.util.Random(seed)
        return FloatArray((seconds * RATE).toInt()) { (r.nextGaussian() * rms).toFloat() }
    }

    /**
     * Adds to [x] a tone of [hz] at [amp] from [startMs] for [lenMs], rising and falling over 1 ms: a sound
     * with a start and an end known to the sample.
     */
    fun burst(x: FloatArray, startMs: Int, lenMs: Int, amp: Float, hz: Double = 1000.0) {
        val start = ms(startMs)
        val n = ms(lenMs)
        val ramp = ms(1)
        for (i in 0 until n) {
            val env = when {
                i < ramp -> 0.5 - 0.5 * cos(PI * i / ramp)
                i >= n - ramp -> 0.5 - 0.5 * cos(PI * (n - 1 - i) / ramp)
                else -> 1.0
            }
            x[start + i] += (amp * env * sin(2 * PI * hz * i / RATE)).toFloat()
        }
    }

    /** Adds to [x] a click at [atMs]: a burst of broadband noise of peak about [amp], dying away in a few ms. */
    fun click(x: FloatArray, atMs: Int, amp: Float, seed: Long = 3) {
        val r = java.util.Random(seed)
        val start = ms(atMs)
        val tau = ms(2).toDouble()
        for (i in 0 until ms(15)) x[start + i] += (amp * (r.nextDouble() * 2 - 1) * exp(-i / tau)).toFloat()
    }
}
