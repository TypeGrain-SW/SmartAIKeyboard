package com.github.dm17ryk.smartaikeyboard.sound

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.IOException
import java.nio.ByteOrder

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
    private const val TIMEOUT_US = 10_000L

    override fun decode(ctx: Context, uri: Uri, maxSeconds: Int): Pcm? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            extractor.setDataSource(ctx, uri, null)
            // A damaged file (a video cut off before its index) may open without an error, with nothing in it.
            if (extractor.trackCount == 0) return null
            val track = soundTrack((0 until extractor.trackCount).map { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) })
                ?: throw NoSoundTrackException()
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(format, null, null, 0)
            c.start()
            run(extractor, c, format, maxSeconds)
        } catch (e: NoSoundTrackException) {
            throw e
        } catch (e: IOException) {
            null
        } catch (e: IllegalStateException) { // a codec that gave up on a damaged file
            null
        } catch (e: IllegalArgumentException) { // a file the phone has no decoder for
            null
        } catch (e: SecurityException) { // the file's app took back the access the picker gave
            null
        } finally {
            try {
                codec?.stop()
            } catch (e: IllegalStateException) {
                // never started
            }
            codec?.release()
            extractor.release()
        }
    }

    /** The first sound track of a file whose tracks have [mimes], or null: a video's picture often comes first. */
    internal fun soundTrack(mimes: List<String?>): Int? = mimes.indexOfFirst { it?.startsWith("audio/") == true }.takeIf { it >= 0 }

    private fun run(extractor: MediaExtractor, codec: MediaCodec, input: MediaFormat, maxSeconds: Int): Pcm? {
        var channels = input.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var float = false
        val sink = MonoSink(maxSeconds).apply { inputRate(input.getInteger(MediaFormat.KEY_SAMPLE_RATE)) }
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        while (true) {
            if (!inputDone) {
                val i = codec.dequeueInputBuffer(TIMEOUT_US)
                if (i >= 0) {
                    val buffer = codec.getInputBuffer(i)!!
                    val n = extractor.readSampleData(buffer, 0)
                    if (n < 0) {
                        codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val o = codec.dequeueOutputBuffer(info, TIMEOUT_US)
            when {
                o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val f = codec.outputFormat
                    sink.inputRate(f.getInteger(MediaFormat.KEY_SAMPLE_RATE))
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                }
                o >= 0 -> {
                    val buffer = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    val chs = channels.coerceAtLeast(1)
                    val frames = info.size / ((if (float) 4 else 2) * chs)
                    for (f in 0 until frames) {
                        if (sink.full) break
                        var sum = 0f
                        for (ch in 0 until chs) sum += if (float) buffer.getFloat() else buffer.getShort() / 32768f
                        sink.add(sum / chs)
                    }
                    codec.releaseOutputBuffer(o, false)
                    val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    if (end || sink.full) break
                }
            }
        }
        return sink.pcm()
    }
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
        val f = (inRate + MAX_RATE - 1) / MAX_RATE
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
    }
}
