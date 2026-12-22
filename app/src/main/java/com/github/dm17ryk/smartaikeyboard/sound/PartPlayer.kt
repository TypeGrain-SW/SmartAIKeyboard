package com.github.dm17ryk.smartaikeyboard.sound

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlin.math.roundToInt

/**
 * Plays parts of a sound one after the other as they are read (#702), so what is heard is what is used, places cut out
 * skipped, and a long file is never held in memory. Some seconds are read ahead: going on after a long place cut out
 * takes a moment, which must not be heard. Other apps' music pauses meanwhile, and a call stops the playing.
 * Louder by the gain given, for a faint recording. Called on the main thread; one plays at a time.
 */
object PartPlayer {
    /** How a playing ended by itself. */
    enum class End {
        PLAYED,
        /** The sound cannot be read any more. */
        UNREADABLE,
        /** The phone does not play it now: a call is going on, or its sound is taken. */
        BUSY,
    }

    private class Run(val parts: List<Cut>, val track: AudioTrack, val audio: AudioManager) {
        @Volatile var stopped = false
        @Volatile var written = 0
        /** Played out or given up, and emptied: its position says nothing any more. */
        @Volatile var ended = false
    }

    private val main = Handler(Looper.getMainLooper())
    private var run: Run? = null

    /** How many times the last playing ran out of sound while there was more to read; for tests. */
    @Volatile internal var gaps = 0
        private set

    val playing: Boolean get() = run != null

    /**
     * Plays [parts] of [source] ([rate] samples a second). [onEnd] is told how it ended, later and on the main thread;
     * not when it was stopped.
     */
    fun play(ctx: Context, source: SoundSource, rate: Int, parts: List<Cut>, gain: Float = 1f, onEnd: (End) -> Unit) {
        stop()
        if (parts.isEmpty()) return
        val track = track(rate)
        if (track == null) {
            main.post { onEnd(End.BUSY) }
            return
        }
        val r = Run(parts, track, ctx.applicationContext.getSystemService(AudioManager::class.java))
        @Suppress("DEPRECATION") // the way every Android the app runs on has
        val given = r.audio.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        if (given == AudioManager.AUDIOFOCUS_REQUEST_FAILED) { // a call is going on
            track.release()
            main.post { onEnd(End.BUSY) }
            return
        }
        run = r
        gaps = 0
        Thread({ loop(source, rate, r, gain, onEnd) }, "own-sounds-play").apply { isDaemon = true }.start()
    }

    /** Another app plays now, or a call came in: this stops, and is started again by the user. */
    private val focus = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) stop()
    }

    /** The sample heard now, or null when nothing plays. */
    fun position(): Int? {
        val r = run?.takeIf { !it.ended } ?: return null
        var played = try {
            r.track.playbackHeadPosition
        } catch (e: IllegalStateException) {
            return null
        }
        for (p in r.parts) {
            if (played < p.length) return p.start + played
            played -= p.length
        }
        return r.parts.last().end
    }

    /** Stops at once. Ask for the [position] before: what is written but not heard yet is thrown away. */
    fun stop() {
        val r = run ?: return
        r.stopped = true
        run = null
        silence(r)
        leaveFocus(r)
    }

    /** Some seconds are written ahead: they are not to sound on. It also frees the thread when it waits to write more. */
    private fun silence(r: Run) {
        try {
            r.track.pause()
            r.track.flush()
        } catch (e: IllegalStateException) {
            // not playing
        }
    }

    @Suppress("DEPRECATION")
    private fun leaveFocus(r: Run) {
        r.audio.abandonAudioFocus(focus)
    }

    private fun loop(source: SoundSource, rate: Int, r: Run, gain: Float, onEnd: (End) -> Unit) {
        var end = End.UNREADABLE
        try {
            r.track.play()
            end = write(source, rate, r, gain)
            gaps = r.track.underrunCount
            playOut(rate, r)
        } catch (e: NoSoundTrackException) {
            end = End.UNREADABLE // the file changed since it was opened
        } catch (e: RuntimeException) {
            Log.w(TAG, "playing stopped", e)
            end = End.BUSY
        } finally {
            r.ended = true
            silence(r)
            main.post {
                r.track.release()
                if (run === r) {
                    run = null
                    leaveFocus(r)
                    onEnd(end)
                }
            }
        }
    }

    /** Writes the parts to the track as it takes them. */
    private fun write(source: SoundSource, rate: Int, r: Run, gain: Float): End {
        var pcm = ShortArray(0)
        var taken = true
        val read = source.readParts(r.parts) { x, n ->
            if (pcm.size < n) pcm = ShortArray(n)
            for (i in 0 until n) pcm[i] = pcm16(x[i] * gain)
            var at = 0
            // In short pieces, so a stop is heard at once.
            while (at < n && taken && !r.stopped) {
                val done = r.track.write(pcm, at, minOf(rate / 20, n - at))
                taken = done > 0
                if (taken) at += done
            }
            r.written += at
            taken && !r.stopped
        }
        return when {
            !taken -> End.BUSY
            !read -> End.UNREADABLE
            else -> End.PLAYED
        }
    }

    /**
     * Waits until what is written is heard. A track shorter than its buffer does not start on older phones until the
     * buffer is full, so silence follows it. The wait has an end of its own, should the phone's sound stand still.
     */
    private fun playOut(rate: Int, r: Run) {
        val silence = ShortArray(rate / 20)
        var toFill = r.track.bufferSizeInFrames
        var waits = (1000L * (r.written - r.track.playbackHeadPosition).coerceAtLeast(0) / rate + END_WAIT_MS) / WAIT_MS
        while (!r.stopped && r.track.playbackHeadPosition < r.written && waits > 0) {
            val n = if (toFill > 0) r.track.write(silence, 0, silence.size, AudioTrack.WRITE_NON_BLOCKING) else 0
            if (n > 0) {
                toFill -= n
            } else {
                Thread.sleep(WAIT_MS)
                waits--
            }
        }
    }

    /** [v] in 16 bits; a sound louder than full, as an mp3 may be, stays at full. */
    internal fun pcm16(v: Float): Short = (v.coerceIn(-1f, 1f) * Short.MAX_VALUE).roundToInt().toShort()

    private fun track(rate: Int): AudioTrack? {
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        return try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(maxOf(min, rate * AHEAD_S * 2))
                .build()
                // Heard soon, not once all of the buffer is filled.
                .also { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) it.setStartThresholdInFrames(rate / 5) }
        } catch (e: UnsupportedOperationException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private const val TAG = "PartPlayer"
    /** Going on after a minute cut out of a long video took up to 2 s on the emulator, out of an mp3 0.4 s: room for a slower phone. */
    private const val AHEAD_S = 4
    private const val END_WAIT_MS = 500L
    private const val WAIT_MS = 20L
}
