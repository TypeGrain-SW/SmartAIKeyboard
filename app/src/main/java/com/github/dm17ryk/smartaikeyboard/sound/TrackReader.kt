package com.github.dm17ryk.smartaikeyboard.sound

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Reads the first sound track of a file from any sample on (#702), as mono samples at no more than
 * [MAX_RATE]: sample n is the same one whether the file is read from its start or from n on.
 *
 * Android's own jump cannot promise that: after it an mp3's times are off by up to 90 ms, and one without a header
 * table does not jump at all. So the packets before the part are stepped over without decoding them (half a second for
 * ten minutes), which keeps the times those of a reading from the start. Decoding begins [PREROLL_US] before the
 * part, as an mp3 or an Opus packet leans on the ones before it.
 *
 * The phone's own decoders read whatever the phone plays: m4a, mp3, ogg and wav among them, and the sound of a video
 * (mp4, webm). A video's picture is never selected, so never read or decoded (#701).
 */
internal class TrackReader(private val ctx: Context, private val uri: Uri) : SoundSource {

    /** What the first decoded buffer tells: its time ([originUs]), and the rates. */
    private class Start(val originUs: Long, val inRate: Int, val factor: Int, val durationUs: Long) {
        val rate: Int get() = inRate / factor
    }

    @Volatile private var start: Start? = null

    override fun rate(): Int? = start()?.rate

    override fun lengthHint(): Int = start()?.let { (it.durationUs / 1e6 * it.rate).toLong().coerceIn(0, MAX_SAMPLES).toInt() } ?: 0

    override fun read(from: Int, onSamples: (FloatArray, Int) -> Boolean): Boolean {
        val s = start() ?: return false
        if (from > 0) {
            var begun = false
            var late = false
            val ok = session { track ->
                decode(track, s, from) { x, n, at ->
                    late = !begun && at > from
                    begun = true
                    !late && drop(x, n, from - at, onSamples)
                }
            }
            // The first piece came after the part's start, as the packets' times left a gap: read it all, always right.
            if (!late) return ok
        }
        return session { track -> decode(track, s, 0) { x, n, at -> drop(x, n, from - at, onSamples) } }
    }

    override fun readParts(parts: List<Cut>, onSamples: (FloatArray, Int) -> Boolean): Boolean {
        val wanted = parts.filter { it.length > 0 }
        if (wanted.size < 2 || wanted.zipWithNext().any { (a, b) -> b.start < a.end }) return super.readParts(wanted, onSamples)
        val s = start() ?: return false
        val taker = PartTaker(wanted, onSamples)
        var late = false
        val ok = session { track ->
            var far = true
            while (far) {
                far = false
                var begun = false
                decode(track, s, taker.next) { x, n, at ->
                    late = !begun && at > taker.next
                    begun = true
                    val part = taker.part
                    if (late || !taker.take(x, n, at)) return@decode false
                    // A part far ahead is gone to by stepping over packets; to a near one, decoding goes on.
                    far = taker.part != part && track.isBefore(timeOf(s, taker.next))
                    !far
                }
            }
        }
        // As in [read]: what the packets' times left a gap in is read the way that is always right.
        return ok && (!late || super.readParts(taker.left(), onSamples))
    }

    /** Hands on [x]'s [n] samples without the first [skip]. */
    private fun drop(x: FloatArray, n: Int, skip: Int, onSamples: (FloatArray, Int) -> Boolean): Boolean {
        if (skip <= 0) return onSamples(x, n)
        if (skip >= n) return true
        x.copyInto(x, 0, skip, n)
        return onSamples(x, n - skip)
    }

    private fun start(): Start? {
        start?.let { return it }
        var found: Start? = null
        session { track ->
            track.decoder(Long.MIN_VALUE) { s ->
                s.run { _, _, us ->
                    found = Start(us, s.rate, factor(s.rate), s.durationUs)
                    false
                }
            }
        }
        return found.also { start = it }
    }

    /** The time decoding begins at to have the samples from [from] on: a little before them. */
    private fun timeOf(s: Start, from: Int): Long =
        if (from == 0) Long.MIN_VALUE else s.originUs + from.toLong() * s.factor * 1_000_000 / s.inRate - PREROLL_US

    /** Decodes from a little before [from]; [onSamples] is told where each piece begins, first the one found first. */
    private fun decode(track: Track, s: Start, from: Int, onSamples: (FloatArray, Int, Int) -> Boolean) {
        val fromUs = timeOf(s, from)
        track.decoder(fromUs) { session ->
            var at = -1L // of the input's samples, the next one to come
            val out = Means(s.factor)
            session.run { x, n, us ->
                if (at < 0) {
                    sameRate(s.inRate, session.rate)
                    at = if (fromUs == Long.MIN_VALUE) 0 else session.opusStart ?: Math.round((us - s.originUs) * s.inRate / 1e6)
                    if (at < 0) at = 0
                    // Means are taken over the same samples as from the start of the file.
                    out.skip = ((s.factor - at % s.factor) % s.factor).toInt()
                }
                val first = (at + out.held()) / s.factor
                at += n
                val m = out.take(x, n)
                m == 0 || onSamples(out.samples, m, first.toInt())
            }
        }
    }

    /** Opens the file for [use]; false when it cannot be read. */
    private fun session(use: (Track) -> Unit): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(ctx, uri, null)
            // A damaged file (a video cut off before its index) may open without an error, with nothing in it.
            if (extractor.trackCount == 0) return false
            val track = soundTrack((0 until extractor.trackCount).map { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) })
                ?: throw NoSoundTrackException()
            extractor.selectTrack(track)
            use(Track(extractor, extractor.getTrackFormat(track)))
            true
        } catch (e: NoSoundTrackException) {
            throw e
        } catch (e: IOException) {
            false
        } catch (e: RuntimeException) {
            // A codec that gave up on a damaged file, a file the phone has no decoder for, a track that does not say its
            // rate, access taken back by the file's app, or whatever else a file or the app it comes from may bring up.
            false
        } finally {
            extractor.release()
        }
    }

    /** The sound track of the open file: its packets are gone through once, from the first on. */
    private class Track(private val extractor: MediaExtractor, private val format: MediaFormat) {
        private val mime = format.getString(MediaFormat.KEY_MIME)!!
        private val opus = mime == MediaFormat.MIMETYPE_AUDIO_OPUS
        private val packet = if (opus) ByteBuffer.allocate(OPUS_MAX_PACKET) else null
        /** The samples in the packets gone by; counted for Opus only. */
        private var passed = 0L

        /** The next packet's time. */
        val time: Long get() = extractor.sampleTime

        /** Whether there are packets to step over on the way to [us]. */
        fun isBefore(us: Long): Boolean = time in 0 until us

        /** Puts the next packet into [buffer]; its size, or less than 0 at the end. [next] goes past it. */
        fun packet(buffer: ByteBuffer): Int {
            val n = extractor.readSampleData(buffer, 0)
            if (opus && n > 0) passed += OpusPacket.samples(buffer, n)
            return n
        }

        fun next(): Boolean = extractor.advance()

        /**
         * Goes to the first packet at [fromUs] or later and lets [use] decode from there. For Opus, the session is told
         * the sample the decoder will begin with: its packets' times are rounded (webm keeps milliseconds), so their
         * lengths are added up instead. The decoder leaves out the same number of samples at its start wherever it starts.
         */
        fun decoder(fromUs: Long, use: (Session) -> Unit) {
            while (time < fromUs) {
                if (packet != null) packet(packet)
                if (!next()) break
            }
            val opusStart = passed.takeIf { opus && fromUs != Long.MIN_VALUE }
            val codec = MediaCodec.createDecoderByType(mime)
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                use(Session(this, codec, format, opusStart))
            } finally {
                try {
                    codec.stop()
                } catch (e: IllegalStateException) {
                    // never started, or it gave up
                }
                codec.release()
            }
        }
    }

    /** One decoder at work. */
    private class Session(private val track: Track, private val codec: MediaCodec, format: MediaFormat, val opusStart: Long?) {
        var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            private set
        val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
        private var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
        private var float = false
        private var mono = FloatArray(0)
        private var shorts = ShortArray(0)
        private var floats = FloatArray(0)

        /** Decodes to the end or until [onMono] (samples, how many, the buffer's time in us) returns false. */
        fun run(onMono: (FloatArray, Int, Long) -> Boolean) {
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var begun = false
            while (true) {
                while (!inputDone) {
                    val i = codec.dequeueInputBuffer(0)
                    if (i < 0) break
                    val n = track.packet(codec.getInputBuffer(i)!!)
                    if (n < 0) {
                        codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(i, 0, n, track.time, 0)
                        track.next()
                    }
                }
                val o = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = codec.outputFormat
                    val now = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    if (begun) sameRate(rate, now)
                    rate = now
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                    float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (o >= 0) {
                    val n = mix(codec.getOutputBuffer(o)!!, info)
                    codec.releaseOutputBuffer(o, false)
                    if (n > 0) begun = true
                    if (n > 0 && !onMono(mono, n, info.presentationTimeUs)) return
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }

        /** The buffer's channels mixed down to one, into [mono]; how many samples. */
        private fun mix(buffer: ByteBuffer, info: MediaCodec.BufferInfo): Int {
            buffer.order(ByteOrder.nativeOrder()).limit(info.offset + info.size).position(info.offset)
            val chs = channels
            val frames = info.size / ((if (float) 4 else 2) * chs)
            val n = frames * chs
            if (mono.size < frames) mono = FloatArray(frames)
            val out = mono
            // Taken out in one go: sample by sample from the buffer, a long file takes three times as long to read.
            if (float) {
                if (floats.size < n) floats = FloatArray(n)
                val x = floats
                buffer.asFloatBuffer().get(x, 0, n)
                mono(x, frames, chs, out)
            } else {
                if (shorts.size < n) shorts = ShortArray(n)
                val x = shorts
                buffer.asShortBuffer().get(x, 0, n)
                mono(x, frames, chs, out)
            }
            return frames
        }
    }

    /** Takes a high rate down by a whole [factor]: each sample the mean of the ones it stands for. */
    internal class Means(private val factor: Int) {
        var samples = FloatArray(0)
            private set
        /** Samples to leave out first, up to the next whole group. */
        var skip = 0
        private var acc = 0f
        private var count = 0

        /** How far the next group's first sample is from the next one to come: ahead by [skip], or back by what is held. */
        fun held(): Int = if (skip > 0) skip else -count

        fun take(x: FloatArray, n: Int): Int {
            if (factor == 1 && skip == 0) {
                samples = x // nothing to take down: the same samples
                return n
            }
            if (samples.size < n || samples === x) samples = FloatArray(n)
            var m = 0
            for (i in 0 until n) {
                if (skip > 0) {
                    skip--
                    continue
                }
                acc += x[i]
                if (++count < factor) continue
                samples[m++] = acc / factor
                acc = 0f
                count = 0
            }
            return m
        }
    }

    internal companion object {
        /** The highest rate a sound is kept at: what a key sound plays at, and more than any ear needs from one. */
        const val MAX_RATE = 48_000

        /** The whole factor [inRate] is taken down by to stay within [MAX_RATE] (192 kHz to 48 kHz, 88.2 kHz to 44.1 kHz). */
        fun factor(inRate: Int): Int = ((inRate + MAX_RATE - 1) / MAX_RATE).coerceAtLeast(1)

        /** Positions count samples at one rate: a file that changes it on the way is read up to there, and that is said. */
        fun sameRate(before: Int, now: Int) = check(now == before) { "the rate changed from $before to $now" }

        /** [frames] of [channels] samples each, 16-bit, one after the other in [x], mixed down to one channel in -1..1. */
        fun mono(x: ShortArray, frames: Int, channels: Int, out: FloatArray) {
            val scale = 1f / (32768f * channels)
            for (f in 0 until frames) {
                var sum = 0
                for (ch in 0 until channels) sum += x[f * channels + ch]
                out[f] = sum * scale
            }
        }

        /** As the other, for samples that are floats already. */
        fun mono(x: FloatArray, frames: Int, channels: Int, out: FloatArray) {
            for (f in 0 until frames) {
                var sum = 0f
                for (ch in 0 until channels) sum += x[f * channels + ch]
                out[f] = sum / channels
            }
        }

        /** The first sound track of a file whose tracks have [mimes], or null: a video's picture often comes first. */
        fun soundTrack(mimes: List<String?>): Int? = mimes.indexOfFirst { it?.startsWith("audio/") == true }.takeIf { it >= 0 }

        /** Longer than this (12 hours) is not counted: positions are whole numbers of samples. */
        private const val MAX_SAMPLES = 12L * 3600 * MAX_RATE
        private const val TIMEOUT_US = 10_000L
        /** Decoded and thrown away before a part: an mp3 leans on up to a fifth of a second before it, Opus on a little more. */
        private const val PREROLL_US = 1_000_000L
        /** More than any Opus packet holds (RFC 6716: 1275 bytes a frame, 120 ms at most). */
        private const val OPUS_MAX_PACKET = 64 * 1024
    }
}

/** Takes [parts], in their order and apart, out of pieces of a sound that come one after the other. */
internal class PartTaker(private val parts: List<Cut>, private val onSamples: (FloatArray, Int) -> Boolean) {
    /** The part being taken, and the next sample of it to come. */
    var part = 0
        private set
    var next = parts.first().start
        private set
    private var piece = FloatArray(0)

    /** What is still to be taken. */
    fun left(): List<Cut> = listOf(Cut(next, parts[part].end)) + parts.drop(part + 1)

    /** Hands on what is wanted of [x]'s [n] samples, the first of them sample [at]; false when no more are wanted. */
    fun take(x: FloatArray, n: Int, at: Int): Boolean {
        while (true) {
            val skip = next - at
            if (skip >= n) return true
            val end = parts[part].end
            val m = minOf(n - skip, end - next)
            if (piece.size < m) piece = FloatArray(m)
            x.copyInto(piece, 0, skip, skip + m)
            next += m
            if (!onSamples(piece, m)) return false
            if (next < end) return true
            if (part == parts.lastIndex) return false
            next = parts[++part].start
        }
    }
}

/** The length of an Opus packet, told by its first bytes (RFC 6716, 3.1). */
internal object OpusPacket {
    /** How many samples at 48 kHz the [size] bytes in [packet] hold. */
    fun samples(packet: ByteBuffer, size: Int): Int {
        if (size < 1) return 0
        val toc = packet.get(0).toInt() and 0xFF
        val config = toc shr 3
        val frame = when {
            config < 12 -> intArrayOf(480, 960, 1920, 2880)[config and 3] // speech
            config < 16 -> intArrayOf(480, 960)[config and 1] // both
            else -> intArrayOf(120, 240, 480, 960)[config and 3] // music
        }
        val frames = when (toc and 3) {
            0 -> 1
            1, 2 -> 2
            else -> if (size < 2) 0 else packet.get(1).toInt() and 0x3F
        }
        return frame * frames
    }
}
