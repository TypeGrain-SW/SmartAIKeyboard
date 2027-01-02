package com.github.dm17ryk.smartaikeyboard.voice.own

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi

/** The microphone for own speech recognition (#998): 16 kHz, one channel. Called on the main thread. */
internal interface Microphone {
    /** Records until [close]; what goes wrong is told, never thrown. */
    fun open(events: Events)

    /**
     * The user is done: nothing more is recorded when this returns, or, while the recorder is still being opened, as soon
     * as it is open. What was recorded until then is still handed on, and then [Events.drained] is told.
     */
    fun finish()

    /** No event comes after this. The microphone is free when it returns, or, while it is still being opened, as soon as it is open. */
    fun close()

    interface Events {
        /** It records; on the main thread. */
        fun opened()

        /** The next [count] samples of [samples], on the microphone's own thread. The array is used again. */
        fun sound(samples: ShortArray, count: Int)

        /** After [finish]: all the sound is handed on; on the microphone's own thread. */
        fun drained()

        /** It does not record, or not any more; on the main thread. */
        fun failed(problem: Problem)
    }

    enum class Problem {
        /** Android does not allow it, or not any more. */
        NOT_ALLOWED,

        /** Another app holds it, or it does not work. */
        BUSY,
    }
}

/**
 * Reads a [Source] on a thread of its own, which ends with the listening. The sound goes from the one buffer
 * to [Microphone.Events.sound] and nowhere else; the buffer is cleared at the end.
 */
internal class ThreadedMicrophone(
    private val onMain: (() -> Unit) -> Unit,
    private val source: () -> Source,
) : Microphone {
    /** Android's recorder. [start] and [read] are called on the microphone's thread, [stop] and [release] on any. */
    interface Source {
        /** Null when it records now. */
        fun start(): Microphone.Problem?

        /** Waits for the next samples; the number of them, or below 0 when there will be none. */
        fun read(into: ShortArray): Int

        /** Why it hears nothing though it reads: another app was given the microphone. Null when all is well. */
        fun problem(): Microphone.Problem?

        /** Records no more, at once; a [read] that waits returns with what it has, the next ones give the rest, then 0. */
        fun stop()

        /** Stops at once and lets go; a [read] that waits returns. */
        fun release()
    }

    private var current: Run? = null

    override fun open(events: Microphone.Events) {
        close()
        val run = Run(events)
        current = run
        Thread(run, "own-speech-mic").apply { isDaemon = true }.start()
    }

    override fun finish() {
        current?.finish()
    }

    override fun close() {
        current?.end()
        current = null
    }

    private inner class Run(private val events: Microphone.Events) : Runnable {
        private val lock = Any()
        private var opened: Source? = null

        @Volatile
        private var ended = false

        /** The user is done: only what is recorded already is still read. */
        @Volatile
        private var isLast = false

        override fun run() {
            val from = source() // records nothing yet
            val isDone = synchronized(lock) {
                if (ended) return from.release()
                if (isLast) opened = from
                isLast
            }
            if (isDone) return drained() // done before it began
            // Not under the lock: Android may take long to open it, and the main thread would wait for that in close() and finish().
            val problem = from.start()
            synchronized(lock) {
                if (ended) return from.release() // closed meanwhile
                opened = from
                if (isLast) from.stop()
            }
            if (problem != null) return fail(problem)
            tell { events.opened() }
            val buffer = ShortArray(BLOCK)
            var blocks = 0
            var rest = 0
            while (!ended) {
                val count = from.read(buffer)
                if (ended) break
                if (isLast) {
                    if (count > 0) events.sound(buffer, count)
                    if (count > 0 && ++rest < MOST_REST) continue
                    drained()
                    break
                }
                if (count < 0) {
                    fail(from.problem() ?: Microphone.Problem.BUSY)
                    break
                }
                if (count > 0) events.sound(buffer, count)
                val now = if (++blocks % LOOK_EVERY == 0) from.problem() else null
                if (now != null) {
                    fail(now)
                    break
                }
            }
            buffer.fill(0)
        }

        private fun drained() {
            synchronized(lock) { letGo() }
            if (!ended) events.drained()
        }

        fun finish() = synchronized(lock) {
            isLast = true
            opened?.stop()
        }

        private fun fail(problem: Microphone.Problem) {
            // Told first: after end() nothing is.
            onMain {
                if (!ended) {
                    end()
                    events.failed(problem)
                }
            }
            // The microphone does not wait for the main thread.
            synchronized(lock) { letGo() }
        }

        private fun tell(event: () -> Unit) = onMain { if (!ended) event() }

        fun end() = synchronized(lock) {
            ended = true
            letGo()
        }

        private fun letGo() {
            opened?.release()
            opened = null
        }
    }

    private companion object {
        /** 0.1 s. */
        const val BLOCK = SAMPLE_RATE / 10

        /** More blocks than the recorder has room for: it did not stop. */
        const val MOST_REST = 20

        /** Asked once a second whether another app got the microphone. */
        const val LOOK_EVERY = 10
    }
}

/** The phone's microphone, tuned by the phone for speech recognition. */
internal fun phoneMicrophone(context: Context): Microphone {
    val app = context.applicationContext
    val main = Handler(Looper.getMainLooper())
    return ThreadedMicrophone(onMain = { main.post(it) }) { PhoneSource(app) }
}

private class PhoneSource(private val context: Context) : ThreadedMicrophone.Source {
    @Volatile
    private var record: AudioRecord? = null

    private fun allowed() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission") // asked for first; a SecurityException is caught too
    override fun start(): Microphone.Problem? {
        if (!allowed()) return Microphone.Problem.NOT_ALLOWED
        return try {
            val least = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (least <= 0) return Microphone.Problem.BUSY
            // Room for a second, so that a busy phone loses nothing between two reads.
            val made = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(least, SAMPLE_RATE * 2),
            )
            record = made
            if (made.state != AudioRecord.STATE_INITIALIZED) return Microphone.Problem.BUSY
            made.startRecording()
            if (made.recordingState == AudioRecord.RECORDSTATE_RECORDING) null else Microphone.Problem.BUSY
        } catch (_: SecurityException) {
            Microphone.Problem.NOT_ALLOWED
        } catch (_: IllegalStateException) {
            Microphone.Problem.BUSY
        } catch (_: IllegalArgumentException) {
            Microphone.Problem.BUSY
        }
    }

    override fun read(into: ShortArray): Int = record?.read(into, 0, into.size) ?: -1

    override fun problem(): Microphone.Problem? = when {
        !allowed() -> Microphone.Problem.NOT_ALLOWED
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && isSilenced() -> Microphone.Problem.BUSY
        else -> null
    }

    /** Android gives an app silence instead of sound while another one may record. */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun isSilenced(): Boolean = try {
        record?.activeRecordingConfiguration?.isClientSilenced == true
    } catch (_: IllegalStateException) {
        false // let go of meanwhile
    }

    override fun stop() {
        try {
            record?.stop()
        } catch (_: IllegalStateException) {
            // it never began, or is let go of
        }
    }

    override fun release() {
        stop()
        val made = record
        record = null
        made?.release()
    }
}
