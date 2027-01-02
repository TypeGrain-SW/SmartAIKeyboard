package com.github.dm17ryk.smartaikeyboard.voice.own

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Evens out the microphone's level (#998): some models lose up to a third of the words of quiet speech, and
 * all of them were measured with sound whose highest peak is [TARGET].
 */
internal object Level {
    const val TARGET = 0.5f

    /** Sound this quiet is made louder no further: it would only raise the noise of a silent room. */
    const val QUIETEST = 0.005f

    fun peak(samples: FloatArray): Float {
        var peak = 0f
        for (x in samples) if (abs(x) > peak) peak = abs(x)
        return peak
    }

    /** A whole piece of speech, brought to [TARGET]. */
    fun whole(samples: FloatArray): FloatArray {
        val gain = TARGET / peak(samples).coerceAtLeast(QUIETEST)
        return FloatArray(samples.size) { samples[it] * gain }
    }
}

/**
 * The same for sound that is still coming: follows its peak, at once when it gets louder and slowly when it
 * gets quieter, so that the pauses between words stay quiet.
 */
internal class RunningLevel {
    private var peak = 0f
    private var gain = 0f

    fun next(samples: FloatArray): FloatArray {
        if (samples.isEmpty()) return samples
        val fallen = peak * (1f - FALL_PER_SECOND * samples.size / SAMPLE_RATE).coerceAtLeast(0f)
        peak = maxOf(Level.peak(samples), fallen, Level.QUIETEST)
        val to = Level.TARGET / peak
        // At once down, as the louder sound would be cut off; up in a slide, as a jump is a click.
        val from = if (gain == 0f) to else minOf(gain, to)
        gain = to
        return FloatArray(samples.size) { samples[it] * (from + (to - from) * it / samples.size) }
    }

    private companion object {
        const val FALL_PER_SECOND = 0.1f
    }
}

/**
 * Takes the hum out of sound that is still coming (#1221): all under [CUT] Hz, where no speech is needed. Under a loud
 * hum of a fan or the mains the detector of pauses found no speech at all, and nothing was written.
 */
internal class LowCut {
    /** One second-order section of a Butterworth high-pass. */
    private class Section(q: Double) {
        private val w = 2 * PI * CUT / SAMPLE_RATE
        private val alpha = sin(w) / (2 * q)
        private val b = (1 + cos(w)) / 2 / (1 + alpha)
        private val a1 = -2 * cos(w) / (1 + alpha)
        private val a2 = (1 - alpha) / (1 + alpha)
        private var x1 = 0.0
        private var x2 = 0.0
        private var y1 = 0.0
        private var y2 = 0.0

        fun next(x: Double): Double {
            val y = b * (x - 2 * x1 + x2) - a1 * y1 - a2 * y2
            x2 = x1
            x1 = x
            y2 = y1
            y1 = y
            return y
        }
    }

    // The two sections of the fourth order.
    private val first = Section(0.5412)
    private val second = Section(1.3066)

    fun next(samples: FloatArray) = FloatArray(samples.size) { second.next(first.next(samples[it].toDouble())).toFloat() }

    private companion object {
        const val CUT = 100.0
    }
}

internal const val SAMPLE_RATE = 16_000

/** Cuts sound that comes in any lengths into blocks of [size] samples. */
internal class Blocks(private val size: Int) {
    private var block = FloatArray(size)
    private var filled = 0

    fun add(samples: FloatArray, take: (FloatArray) -> Unit) {
        var at = 0
        while (at < samples.size) {
            val n = minOf(size - filled, samples.size - at)
            samples.copyInto(block, filled, at, at + n)
            filled += n
            at += n
            if (filled == size) {
                val full = block
                block = FloatArray(size)
                filled = 0
                take(full)
            }
        }
    }

    /** The samples left, with silence up to a whole block. */
    fun rest(take: (FloatArray) -> Unit) {
        if (filled > 0) add(FloatArray(size - filled), take)
    }
}
