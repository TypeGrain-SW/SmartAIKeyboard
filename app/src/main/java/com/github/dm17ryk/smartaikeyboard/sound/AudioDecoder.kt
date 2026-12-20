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
 * Turns a sound file the user picked (#542) into mono samples. Behind an interface so the rest of the
 * work (cleaning, cutting, saving) runs in unit tests, where Android's decoders do not.
 */
fun interface AudioDecoder {
    /** The first [maxSeconds] of the sound at [uri] as mono samples, or null when it cannot be read. Slow: off the main thread. */
    fun decode(ctx: Context, uri: Uri, maxSeconds: Int): Pcm?
}

/**
 * The phone's own decoders (MediaExtractor and MediaCodec): whatever the phone plays, m4a, mp3, ogg and
 * wav among them. Every channel is mixed down to one.
 */
object MediaDecoder : AudioDecoder {
    private const val TIMEOUT_US = 10_000L

    override fun decode(ctx: Context, uri: Uri, maxSeconds: Int): Pcm? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            extractor.setDataSource(ctx, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(format, null, null, 0)
            c.start()
            run(extractor, c, format, maxSeconds)
        } catch (e: IOException) {
            null
        } catch (e: IllegalStateException) { // a codec that gave up on a damaged file
            null
        } catch (e: IllegalArgumentException) { // a file the phone has no decoder for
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

    private fun run(extractor: MediaExtractor, codec: MediaCodec, input: MediaFormat, maxSeconds: Int): Pcm? {
        var rate = input.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = input.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var float = false
        var out = FloatArray(rate * 4)
        var size = 0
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
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                }
                o >= 0 -> {
                    val buffer = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    val max = rate * maxSeconds
                    val chs = channels.coerceAtLeast(1)
                    val frames = info.size / ((if (float) 4 else 2) * chs)
                    val take = minOf(frames, max - size).coerceAtLeast(0)
                    if (out.size < size + take) out = out.copyOf(maxOf(out.size * 2, size + take))
                    for (f in 0 until take) {
                        var sum = 0f
                        for (ch in 0 until chs) sum += if (float) buffer.getFloat() else buffer.getShort() / 32768f
                        out[size++] = sum / chs
                    }
                    codec.releaseOutputBuffer(o, false)
                    val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    if (end || size >= max) break
                }
            }
        }
        return if (size == 0 || rate <= 0) null else Pcm(out.copyOf(size), rate)
    }
}
