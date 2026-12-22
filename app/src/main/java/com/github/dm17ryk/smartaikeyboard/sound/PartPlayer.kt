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
 * skipped, and a long file is never held in memory. Two seconds are read ahead: opening the file again after a place cut
 * out takes a moment, which must not be heard. Other apps' music pauses meanwhile, and a call stops the playing.
 * Called on the main thread; one plays at a time.
 */
object PartPlayer {
    private class Run(val parts: List<Cut>, val track: AudioTrack, val audio: AudioManager) {
        @Volatile var stopped = false
        @Volatile var written = 0
    }

    private val main = Handler(Looper.getMainLooper())
    private var run: Run? = null

    /** How many times the last playing ran out of sound while there was more to read; for tests. */
    @Volatile internal var gaps = 0
        private set

    val playing: Boolean get() = run != null

    /**
     * Plays [parts] of [source] ([rate] samples a second). [onEnd] is called when they are played to their end (true), or
     * when the sound cannot be read or played (false); not when stopped.
     */
    fun play(ctx: Context, source: SoundSource, rate: Int, parts: List<Cut>, onEnd: (Boolean) -> Unit) {
        stop()
        if (parts.isEmpty()) return
        val track = track(rate)
        if (track == null) {
            main.post { onEnd(false) }
            return
        }
        val r = Run(parts, track, ctx.applicationContext.getSystemService(AudioManager::class.java))
        @Suppress("DEPRECATION") // the way every Android the app runs on has
        val given = r.audio.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        if (given == AudioManager.AUDIOFOCUS_REQUEST_FAILED) { // a call is going on
            track.release()
            return
        }
        run = r
        gaps = 0
        Thread({ loop(source, rate, r, onEnd) }, "own-sounds-play").apply { isDaemon = true }.start()
    }

    /** Another app plays now, or a call came in: this stops, and is started again by the user. */
    private val focus = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) stop()
    }

    /** The sample heard now, or null when nothing plays. */
    fun position(): Int? {
        val r = run ?: return null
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

    fun stop() {
        val r = run ?: return
        r.stopped = true
        run = null
        leaveFocus(r)
    }

    @Suppress("DEPRECATION")
    private fun leaveFocus(r: Run) {
        r.audio.abandonAudioFocus(focus)
    }

    private fun loop(source: SoundSource, rate: Int, r: Run, onEnd: (Boolean) -> Unit) {
        var ok = false
        try {
            r.track.play()
            ok = write(source, rate, r)
            gaps = r.track.underrunCount
            playOut(rate, r)
        } catch (e: NoSoundTrackException) {
            ok = false // the file changed since it was opened
        } catch (e: RuntimeException) {
            Log.w(TAG, "playing stopped", e)
            ok = false
        } finally {
            try {
                r.track.pause()
                r.track.flush()
            } catch (e: IllegalStateException) {
                // not playing
            }
            main.post {
                r.track.release()
                if (run === r) {
                    run = null
                    leaveFocus(r)
                    onEnd(ok)
                }
            }
        }
    }

    /** Writes the parts to the track as it takes them; false when the sound cannot be read. */
    private fun write(source: SoundSource, rate: Int, r: Run): Boolean {
        var pcm = ShortArray(0)
        for (p in r.parts) {
            var left = p.length
            if (r.stopped) return true
            val read = source.read(p.start) { x, n ->
                val m = minOf(n, left)
                if (pcm.size < m) pcm = ShortArray(m)
                for (i in 0 until m) pcm[i] = pcm16(x[i])
                var at = 0
                // In short pieces, so a stop is heard at once.
                while (at < m && !r.stopped) {
                    val done = r.track.write(pcm, at, minOf(rate / 20, m - at))
                    if (done <= 0) return@read false
                    at += done
                    r.written += done
                }
                left -= m
                left > 0 && !r.stopped
            }
            if (!read) return false
        }
        return true
    }

    /**
     * Waits until what is written is heard. A track shorter than its buffer does not start on older phones until the
     * buffer is full, so silence follows it. The wait has an end of its own, should the phone's sound stand still.
     */
    private fun playOut(rate: Int, r: Run) {
        val silence = ShortArray(rate / 20)
        var waits = (1000L * (r.written - r.track.playbackHeadPosition).coerceAtLeast(0) / rate + END_WAIT_MS) / WAIT_MS
        while (!r.stopped && r.track.playbackHeadPosition < r.written && waits > 0) {
            if (r.track.write(silence, 0, silence.size, AudioTrack.WRITE_NON_BLOCKING) > 0) continue
            Thread.sleep(WAIT_MS)
            waits--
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
                // Heard soon, not once all two seconds are read.
                .also { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) it.setStartThresholdInFrames(rate / 5) }
        } catch (e: UnsupportedOperationException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private const val TAG = "PartPlayer"
    private const val AHEAD_S = 2
    private const val END_WAIT_MS = 500L
    private const val WAIT_MS = 20L
}
