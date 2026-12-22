package com.github.dm17ryk.smartaikeyboard.sound

import android.content.Context
import android.net.Uri
import java.io.IOException

/**
 * Turns a sound or video file the user picked (#542, #701) into mono samples. Behind an interface so the rest of the
 * work (cleaning, cutting, saving) runs in unit tests, where Android's decoders do not.
 */
fun interface AudioDecoder {
    /**
     * The first [maxSeconds] of the sound at [uri] as mono samples, or null when it cannot be read. Throws
     * [NoSoundTrackException] when it was read and holds no sound. Slow: off the main thread.
     */
    fun decode(ctx: Context, uri: Uri, maxSeconds: Int): Pcm?
}

/** The file was read, but has no sound track: a video without sound (#701). */
class NoSoundTrackException : IOException("no sound track")

/**
 * The phone's own decoders (MediaExtractor and MediaCodec): whatever the phone plays, m4a, mp3, ogg and
 * wav among them, and the sound of a video (mp4, webm). Only the first sound track is read: a video's picture is
 * never selected, so never read or decoded (#701). Every channel is mixed down to one.
 */
object MediaDecoder : AudioDecoder {
    override fun decode(ctx: Context, uri: Uri, maxSeconds: Int): Pcm? {
        val reader = TrackReader(ctx, uri)
        val sink = MonoSink(maxSeconds)
        sink.inputRate(reader.rate() ?: return null)
        val read = reader.read(0) { x, n ->
            for (i in 0 until n) sink.add(x[i])
            !sink.full
        }
        return if (read) sink.pcm() else null
    }

    /** The first sound track of a file whose tracks have [mimes], or null: a video's picture often comes first. */
    internal fun soundTrack(mimes: List<String?>): Int? = mimes.indexOfFirst { it?.startsWith("audio/") == true }.takeIf { it >= 0 }
}

/**
 * Gathers a decoded sound's mono samples (#542) at no more than [MAX_RATE]: a file at a higher rate is taken down
 * by a whole factor (192 kHz to 48 kHz, 88.2 kHz to 44.1 kHz), each sample the mean of the ones it stands for. So
 * the first [maxSeconds] take at most [MAX_RATE] x [maxSeconds] samples, whatever the file's rate, and the arrays
 * the cleaning makes from them are as bounded: a long file at a high rate no longer runs a small heap out.
 */
internal class MonoSink(private val maxSeconds: Int) {
    /** The rate of the gathered samples; 0 before any input rate. */
    var rate = 0
        private set
    private var factor = 1
    private var out = FloatArray(0)
    private var size = 0
    private var acc = 0f
    private var count = 0

    /** Whether [maxSeconds] are gathered: later samples are left out. */
    val full: Boolean get() = rate > 0 && size >= rate * maxSeconds

    /** The decoder's sample rate, at the start or when it reports a new one. */
    fun inputRate(inRate: Int) {
        if (inRate <= 0) return
        val f = factor(inRate)
        if (f == factor && inRate / f == rate) return
        factor = f
        rate = inRate / f
        acc = 0f
        count = 0
    }

    /** One mono sample at the input rate. */
    fun add(sample: Float) {
        if (rate <= 0 || full) return
        acc += sample
        if (++count < factor) return
        val max = rate * maxSeconds
        if (out.size <= size) out = out.copyOf(minOf(max, maxOf(out.size * 2, rate)))
        out[size++] = acc / factor
        acc = 0f
        count = 0
    }

    /** The samples gathered, or null when there are none. */
    fun pcm(): Pcm? = if (size == 0 || rate <= 0) null else Pcm(out.copyOf(size), rate)

    companion object {
        /** The highest rate a sound is kept at: what a key sound plays at, and more than any ear needs from one. */
        const val MAX_RATE = 48_000

        /** The whole factor [inRate] is taken down by to stay within [MAX_RATE]. */
        fun factor(inRate: Int): Int = (inRate + MAX_RATE - 1) / MAX_RATE
    }
}
