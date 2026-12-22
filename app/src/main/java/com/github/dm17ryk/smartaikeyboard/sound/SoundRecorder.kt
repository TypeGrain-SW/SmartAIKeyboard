package com.github.dm17ryk.smartaikeyboard.sound

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Records the user's own key sounds (#542) in Settings, and only there: the keyboard never records. The
 * sound stays in memory (mono, 16-bit) and goes to [onDone] when [stop] is called or [RecordingCleanup.MAX_SECONDS]
 * are up; it is never written to a file. [onTick] gets the seconds recorded so far, once a second. Both
 * are called on the main thread.
 */
class SoundRecorder(private val onTick: (Int) -> Unit, private val onDone: (Recording?) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var stopping = false
    @Volatile private var touchedAt: Long? = null
    @Volatile var running = false
        private set

    /** Starts recording; false when the microphone is not allowed or could not be opened. */
    @SuppressLint("MissingPermission") // checked first thing below; a SecurityException is caught too
    fun start(ctx: Context): Boolean {
        if (running) return true
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return false
        val (record, rate) = RATES.firstNotNullOfOrNull { rate ->
            val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) return@firstNotNullOfOrNull null
            val r = try {
                AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 4)
            } catch (e: IllegalArgumentException) {
                return@firstNotNullOfOrNull null
            } catch (e: SecurityException) {
                return@firstNotNullOfOrNull null
            }
            if (r.state == AudioRecord.STATE_INITIALIZED) r to rate else { r.release(); null }
        } ?: return false
        try {
            record.startRecording()
        } catch (e: IllegalStateException) {
            record.release()
            return false
        }
        touchedAt = null
        stopping = false
        running = true
        Thread({ loop(record, rate) }, "own-sounds-record").apply { isDaemon = true }.start()
        return true
    }

    /**
     * Ends the recording; [onDone] follows with what was recorded. [touchedAt] is when the finger touched Stop
     * ([SystemClock.uptimeMillis]), so the tap can be left out (#665); null when no finger ended it.
     */
    fun stop(touchedAt: Long? = null) {
        if (stopping) return
        this.touchedAt = touchedAt
        stopping = true
    }

    private fun loop(record: AudioRecord, rate: Int) {
        val data = ShortArray(rate * RecordingCleanup.MAX_SECONDS)
        var size = 0
        var second = 0
        var readAt = SystemClock.uptimeMillis()
        try {
            while (!stopping && size < data.size) {
                val n = record.read(data, size, minOf(rate / 20, data.size - size))
                if (n < 0) break
                size += n
                readAt = SystemClock.uptimeMillis()
                if (size / rate > second) {
                    second = size / rate
                    val s = second
                    main.post { onTick(s) }
                }
            }
            record.stop()
        } catch (e: IllegalStateException) {
            // stopped from outside: what was read is kept
        } finally {
            record.release()
        }
        val stopAt = touchedAt?.let { sampleAt(it, readAt, size, rate) }
        val recording = if (size == 0) null else Recording(Pcm(FloatArray(size) { data[it] / 32768f }, rate), stopAt)
        data.fill(0) // the raw recording does not linger in memory
        main.post {
            running = false
            onDone(recording)
        }
    }

    companion object {
        /** 48 kHz, the usual output rate of phone audio; 44.1 kHz where the microphone does not offer it. */
        private val RATES = listOf(48_000, 44_100)

        /** The sample recorded at [time], when the last of [size] samples at [rate] was read at [readAt] (both in ms). */
        internal fun sampleAt(time: Long, readAt: Long, size: Int, rate: Int): Int =
            (size - (readAt - time) * rate / 1000).coerceIn(0L, size.toLong()).toInt()
    }
}
