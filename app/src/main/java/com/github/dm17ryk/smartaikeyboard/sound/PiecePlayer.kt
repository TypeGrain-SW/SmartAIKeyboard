package com.github.dm17ryk.smartaikeyboard.sound

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.roundToInt

/** Plays one of the user's own sounds while they are being made (#542), before they are a pack. */
object PiecePlayer {
    private var track: AudioTrack? = null

    /** What is played, until it is stopped, as on leaving the page; for tests, where the player itself refuses. */
    internal var last: FloatArray? = null
        private set

    /** Plays [samples] at [rate], stopping the sound played before. Call on the main thread. */
    fun play(samples: FloatArray, rate: Int) {
        stop()
        if (samples.isEmpty()) return
        val pcm = ShortArray(samples.size) { (samples[it].coerceIn(-1f, 1f) * Short.MAX_VALUE).roundToInt().toShort() }
        val t = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
        } catch (e: UnsupportedOperationException) {
            return
        } catch (e: IllegalArgumentException) {
            return
        }
        if (t.write(pcm, 0, pcm.size) < 0) {
            t.release()
            return
        }
        track = t
        try {
            t.play()
        } catch (e: IllegalStateException) {
            stop()
        }
        last = samples
    }

    /** Stops and frees the sound playing, if any. */
    fun stop() {
        track?.let {
            try {
                it.stop()
            } catch (e: IllegalStateException) {
                // not playing
            }
            it.release()
        }
        track = null
        last = null
    }
}
