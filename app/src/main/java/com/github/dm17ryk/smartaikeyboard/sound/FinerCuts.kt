package com.github.dm17ryk.smartaikeyboard.sound

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * What goes beyond the cut at pauses ([RecordingCleanup.findCuts], which it leaves as it is), #696: sounds made so
 * quickly that no pause is between them, and stray clicks among the sounds.
 *
 * The numbers were chosen on half of the app's own recorded sounds, joined into takes, and checked on the other half
 * (FinerCutsTableTest).
 */
object FinerCuts {
    /** Loudness is followed over this long: a key's two clacks and a voice's own flutter are no dips in it. */
    const val WINDOW_MS = 25
    /** A dip parts two sounds when it is under this share (-14 dB) of the quieter of the two peaks around it. */
    const val DIP = 0.2
    /** A peak under this share of the sound's loudest is its decay, not a sound. */
    const val LEAST_PEAK = 0.1
    /** No part is shorter than this. */
    const val MIN_PART_MS = 60

    /** A stray click is shorter than this share of what the other sounds are... */
    const val STRAY_LENGTH = 0.3
    /** ...and quieter than this share of them (-12 dB). */
    const val STRAY_LOUDNESS = 0.25
    /** With fewer others than this, nothing tells what is usual. */
    const val STRAY_OTHERS = 4

    /** [cuts] of [x] at [rate], those with clear dips in their loudness split there; the others as they are. */
    fun split(x: FloatArray, rate: Int, cuts: List<Cut>): List<Cut> = split(cuts, dips(x, rate, cuts)).flatten()

    /** A place to split sound number [sound] at: the sample [at], where it is this [deep], 0 for silence. */
    class Dip(val sound: Int, val at: Int, val deep: Double)

    /** The clear dips in the loudness of each of [cuts] of [x] at [rate], where [loudness] is that of [x]. */
    fun dips(x: FloatArray, rate: Int, cuts: List<Cut>, loudness: DoubleArray = loudness(x, rate)): List<Dip> {
        val hop = hop(rate)
        return cuts.flatMapIndexed { i, cut ->
            val from = cut.start / hop
            val to = min(loudness.size, (cut.end + hop - 1) / hop)
            val dips = mutableListOf<Pair<Int, Double>>()
            if (to > from) dips(loudness, from, to, (from until to).maxOf { loudness[it] } * LEAST_PEAK, dips)
            dips.map { (step, deep) -> Dip(i, quietest(x, step * hop, hop), deep) }.filter { it.at > cut.start && it.at < cut.end }
        }
    }

    /** The parts of each of [cuts], split at [dips]. */
    fun split(cuts: List<Cut>, dips: List<Dip>): List<List<Cut>> = cuts.mapIndexed { i, cut ->
        (listOf(cut.start) + dips.filter { it.sound == i }.map { it.at }.sorted() + cut.end).zipWithNext { a, b -> Cut(a, b) }
    }

    /** Which of [cuts] in [x] at [rate] are stray clicks: much shorter and much quieter than the others are. */
    fun stray(x: FloatArray, rate: Int, cuts: List<Cut>): Set<Int> {
        if (cuts.size <= STRAY_OTHERS) return emptySet()
        val lengths = cuts.map { it.length.toDouble() }
        val levels = cuts.map { RecordingCleanup.loudness(x.copyOfRange(it.start, it.end), rate).toDouble() }
        return cuts.indices.filter { i ->
            lengths[i] < STRAY_LENGTH * median(lengths, i) && levels[i] < STRAY_LOUDNESS * median(levels, i)
        }.toSet()
    }

    /** The median of [v] without its value [but]. */
    private fun median(v: List<Double>, but: Int): Double {
        val s = v.filterIndexed { i, _ -> i != but }.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    /** How loud [x] at [rate] is, a thousand times a second. It goes through all of [x]: not for the main thread. */
    fun loudness(x: FloatArray, rate: Int): DoubleArray = loudness(x, hop(rate), RecordingCleanup.ms(WINDOW_MS, rate))

    private fun hop(rate: Int): Int = max(1, rate / 1000)

    /** The RMS of [x] over [window] samples around each [hop]th one: summed on the way, as a recording may be a minute long. */
    private fun loudness(x: FloatArray, hop: Int, window: Int): DoubleArray {
        var a = 0
        var b = 0
        var sum = 0.0
        return DoubleArray((x.size + hop - 1) / hop) { k ->
            val to = min(x.size, k * hop + window / 2)
            while (b < to) sum += x[b].toDouble() * x[b++]
            val from = max(0, k * hop - window / 2)
            while (a < from) sum -= x[a].toDouble() * x[a++]
            // In silence after a sound the rounding may leave less than nothing.
            sqrt(max(0.0, sum) / max(1, b - a))
        }
    }

    /** Adds to [found] the steps of [e] in [from] until [to] to split at: the deepest dip, then those on each side of it. */
    private fun dips(e: DoubleArray, from: Int, to: Int, leastPeak: Double, found: MutableList<Pair<Int, Double>>) {
        if (to - from < 2 * MIN_PART_MS) return
        val after = DoubleArray(to - from)
        var peak = 0.0
        for (i in to - 1 downTo from) {
            peak = max(peak, e[i])
            after[i - from] = peak
        }
        var best = -1
        var least = DIP
        peak = 0.0
        for (i in from until to) {
            peak = max(peak, e[i])
            if (i < from + MIN_PART_MS || i >= to - MIN_PART_MS) continue
            val quieter = min(peak, after[i - from])
            if (quieter >= leastPeak && e[i] < least * quieter) {
                least = e[i] / quieter
                best = i
            }
        }
        if (best < 0) return
        found += best to least
        dips(e, from, best, leastPeak, found)
        dips(e, best, to, leastPeak, found)
    }

    /** The sample nearest to nothing within [reach] of [at]: a split there makes no click. */
    private fun quietest(x: FloatArray, at: Int, reach: Int): Int =
        (max(0, at - reach)..min(x.size - 1, at + reach)).minByOrNull { abs(x[it]) } ?: at
}
