package com.github.dm17ryk.smartaikeyboard.sound

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlin.math.roundToInt

/**
 * Plays parts of a sound one after the other as they are read (#702), so what is heard is what is used, places cut out
 * skipped, and a long file is never held in memory. Louder by [gain][play], for a faint recording. Called on the main thread; one plays at a time.
 */
object PartPlayer {
    private class Run(val parts: List<Cut>, val track: AudioTrack) {
        @Volatile var stopped = false
        @Volatile var written = 0
    }

    private val main = Handler(Looper.getMainLooper())
    private var run: Run? = null

    val playing: Boolean get() = run != null

    /** Plays [parts] of [source] ([rate] samples a second); [onEnd] is called when they are played to their end, not when stopped. */
    fun play(source: SoundSource, rate: Int, parts: List<Cut>, gain: Float = 1f, onEnd: () -> Unit) {
        stop()
        if (parts.isEmpty()) return
        val track = track(rate) ?: return
        val r = Run(parts, track)
        run = r
        Thread({ loop(source, rate, r, gain, onEnd) }, "own-sounds-play").apply { isDaemon = true }.start()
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
        run?.stopped = true
        run = null
    }

    private fun loop(source: SoundSource, rate: Int, r: Run, gain: Float, onEnd: () -> Unit) {
        try {
            r.track.play()
            var pcm = ShortArray(0)
            for (p in r.parts) {
                var left = p.length
                if (r.stopped) break
                source.read(p.start) { x, n ->
                    val m = minOf(n, left)
                    if (pcm.size < m) pcm = ShortArray(m)
                    for (i in 0 until m) pcm[i] = ((x[i] * gain).coerceIn(-1f, 1f) * Short.MAX_VALUE).roundToInt().toShort()
                    var at = 0
                    // In short pieces, so a stop is heard at once.
                    while (at < m && !r.stopped) {
                        val done = r.track.write(pcm, at, minOf(rate / 20, m - at))
                        if (done <= 0) break
                        at += done
                        r.written += done
                    }
                    left -= m
                    left > 0 && !r.stopped
                }
            }
            // What is written is still being heard; the wait has an end of its own, should the phone's sound stand still.
            val until = SystemClock.uptimeMillis() + 1000L * r.track.bufferSizeInFrames / rate + END_WAIT_MS
            while (!r.stopped && r.track.playbackHeadPosition < r.written && SystemClock.uptimeMillis() < until) Thread.sleep(20)
        } catch (e: IllegalStateException) {
            // the phone took the sound away
        } catch (e: NoSoundTrackException) {
            // the file changed since it was opened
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
                    onEnd()
                }
            }
        }
    }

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
                .setBufferSizeInBytes(maxOf(min, rate / 5 * 2))
                .build()
        } catch (e: UnsupportedOperationException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private const val END_WAIT_MS = 500L
}
