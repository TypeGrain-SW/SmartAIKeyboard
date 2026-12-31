package com.github.dm17ryk.smartaikeyboard.sim

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Fits where a finger lands around the key it aims at, from the offsets a keyboard logs.
 *
 * A key logs every touch that lands on it, whatever key was aimed at: a finger that lands right of
 * its key logs on the next key, near that key's left edge. With keys side by side every [period]
 * (1 key width across; a row apart down), and fingers aiming about as often at a key as at its
 * neighbours, the offsets one key logs follow a normal wrapped around the key: the sum of the
 * same normal centred on this key and on each neighbour. Its maximum-likelihood fit gives the
 * finger's own mean and spread, the part that lands off the key included.
 *
 * A plain mean and spread of the logged offsets come out wrong both ways: the spread too narrow
 * (the tail is logged on other keys) and the edges too full (the neighbours' tails).
 */
internal object KeyNormal {

    data class Fit(val mean: Double, val sd: Double)

    private const val MIN_SD = 0.02
    private const val MAX_SD_PERIODS = 0.6
    private const val COARSE = 0.02
    private const val FINE = 0.002
    /** Neighbours either side summed in the wrapped density; further ones add nothing at these spreads. */
    private const val WRAPS = 3

    fun fit(samples: DoubleArray, period: Double): Fit {
        require(samples.isNotEmpty())
        val half = period / 2
        val maxSd = MAX_SD_PERIODS * period
        // The logs have two decimals: each place once, with how many touches it had (-0.0 is 0.0).
        val places = samples.map { it + 0.0 }.sorted().toDoubleArray().let { all -> all.indices.filter { it == 0 || all[it] != all[it - 1] }.map { all[it] }.toDoubleArray() }
        val touches = IntArray(places.size).also { n -> for (x in samples) n[places.binarySearch(x + 0.0)]++ }
        var best = Fit(0.0, MIN_SD)
        var bestLl = Double.NEGATIVE_INFINITY
        fun scan(means: Steps, sds: Steps) {
            for (m in means) for (s in sds) {
                val ll = logLikelihood(places, touches, m, s, period) - samples.size * ln(s)
                if (ll > bestLl) { bestLl = ll; best = Fit(m, s) }
            }
        }
        scan(Steps(-half, half, COARSE), Steps(MIN_SD, maxSd, COARSE))
        val c = best
        scan(Steps(c.mean - COARSE, c.mean + COARSE, FINE), Steps(maxOf(MIN_SD, c.sd - COARSE), minOf(maxSd, c.sd + COARSE), FINE))
        return best
    }

    /** Share of a normal ([mean], [sd]) that falls inside [[low], [high]]. */
    fun inside(mean: Double, sd: Double, low: Double, high: Double): Double = cdf((high - mean) / sd) - cdf((low - mean) / sd)

    /** Of the touches at [xs], [n] at each, without the share of ln([s]) that all have. */
    private fun logLikelihood(xs: DoubleArray, n: IntArray, m: Double, s: Double, period: Double): Double {
        var sum = 0.0
        for ((i, x) in xs.withIndex()) {
            var density = 0.0
            for (c in -WRAPS..WRAPS) {
                val z = (x - m - c * period) / s
                density += exp(-0.5 * z * z)
            }
            sum += n[i] * ln(density + 1e-300)
        }
        return sum
    }

    /** Standard normal CDF (Abramowitz and Stegun 7.1.26, error under 1.5e-7). */
    fun cdf(z: Double): Double {
        val x = abs(z) / sqrt(2.0)
        val t = 1.0 / (1.0 + 0.3275911 * x)
        val y = 1.0 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * exp(-x * x)
        return if (z >= 0) 0.5 * (1.0 + y) else 0.5 * (1.0 - y)
    }

    /** [start] to [end] (inclusive, within rounding) in steps of [step]. */
    private class Steps(private val start: Double, private val end: Double, private val step: Double) : Iterable<Double> {
        override fun iterator(): Iterator<Double> = object : Iterator<Double> {
            var i = 0
            override fun hasNext() = start + i * step <= end + step / 2
            override fun next() = start + step * i++
        }
    }
}
