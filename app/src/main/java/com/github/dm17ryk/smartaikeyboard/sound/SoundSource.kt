package com.github.dm17ryk.smartaikeyboard.sound

import java.io.IOException

/** The file was read, but has no sound track: a video without sound (#701). */
class NoSoundTrackException : IOException("no sound track")

/**
 * A sound the user's own key sounds are cut from (#702), read from any sample on: a file ([TrackReader]) or a
 * recording in memory ([MemorySource]). One channel; positions count samples at [rate]. Slow: off the main thread.
 */
interface SoundSource {
    /** Samples a second, or null when it cannot be read. Throws [NoSoundTrackException] when it was read and holds no sound. */
    fun rate(): Int?

    /** How many samples it says it has: only a hint, as a file may be wrong about it; 0 when it does not say. */
    fun lengthHint(): Int

    /** Its rumble is taken out already ([RecordingCleanup.highPassed]). */
    val filtered: Boolean get() = false

    /**
     * Gives the samples from [from] on, piece by piece, to [onSamples] (an array used again, and how many of it), until
     * that returns false or the sound ends. False when it cannot be read.
     */
    fun read(from: Int, onSamples: (FloatArray, Int) -> Boolean): Boolean

    /**
     * As [read], for [parts] in their order: their samples one after the other, without what is between. A file goes on
     * to the next part from where it is: opening it again deep inside takes seconds, and playing would stop for them.
     */
    fun readParts(parts: List<Cut>, onSamples: (FloatArray, Int) -> Boolean): Boolean {
        for (p in parts) {
            var left = p.length
            var wanted = true
            val ok = left == 0 || read(p.start) { x, n ->
                val m = minOf(n, left)
                left -= m
                wanted = onSamples(x, m)
                wanted && left > 0
            }
            if (!ok) return false
            if (!wanted) return true
        }
        return true
    }

    /** The samples of [parts], one after the other; fewer when the sound ends before, null when it cannot be read. */
    fun gather(parts: List<Cut>): FloatArray? {
        val out = FloatArray(parts.sumOf { it.length })
        var size = 0
        val ok = readParts(parts) { x, n ->
            x.copyInto(out, size, 0, n)
            size += n
            true
        }
        if (!ok) return null
        return if (size == out.size) out else out.copyOf(size)
    }
}

/** A sound held in memory: a recording just made. */
class MemorySource(private val samples: FloatArray, private val rate: Int, override val filtered: Boolean = false) : SoundSource {
    override fun rate(): Int = rate
    override fun lengthHint(): Int = samples.size

    override fun read(from: Int, onSamples: (FloatArray, Int) -> Boolean): Boolean {
        val piece = FloatArray(PIECE)
        var at = from.coerceAtLeast(0)
        while (at < samples.size) {
            val n = minOf(PIECE, samples.size - at)
            samples.copyInto(piece, 0, at, at + n)
            if (!onSamples(piece, n)) break
            at += n
        }
        return true
    }

    private companion object {
        const val PIECE = 4096
    }
}
