package com.github.dm17ryk.smartaikeyboard.voice.own

import android.content.ComponentCallbacks2
import java.util.concurrent.atomic.AtomicInteger

/**
 * Typegrain's own speech recognition (#998): sound in, [SpeechEvent]s out, all on the phone. It knows
 * nothing of the microphone, the keyboard or the settings; nothing uses it yet.
 *
 * - All work is on the [worker]'s one thread, the models themselves run on two. The model is loaded by the
 *   first [listen]; the sound that comes meanwhile waits.
 * - One time of listening at a time: a new one cancels the one before.
 * - The model stays loaded for [KEEP_MS] after its last use, as people speak again soon, and goes at once
 *   when memory is short ([onTrimMemory], and a look at it every [LOOK_MS] while nobody speaks).
 * - Neither sound nor text is ever logged or written to a file. What the library throws is not passed on
 *   either, as its message may hold a word: there is only [Refusal].
 */
class OwnSpeech internal constructor(
    private val loader: ModelLoader,
    private val worker: Worker,
    /** Runs the events, one after the other: on Android the main thread. */
    private val answers: (() -> Unit) -> Unit,
    private val memory: () -> Memory,
) {
    /** One thread, on which everything runs in order. */
    internal interface Worker {
        fun post(task: () -> Unit)

        /** Runs [task] after [delayMs]; the answer takes it back. */
        fun after(delayMs: Long, task: () -> Unit): () -> Unit
    }

    /** The phone's memory, in MB. */
    internal data class Memory(
        val total: Long,
        /** What can be taken before Android begins to end other apps. */
        val free: Long,
        /** Android says that memory is short now. */
        val short: Boolean = false,
        /** Android counts the phone among those with little memory. */
        val smallPhone: Boolean = false,
    )

    @Volatile
    private var current: Session? = null

    // Below: on the worker's thread only.
    private var model: OwnModel? = null
    private var loaded: LoadedModel? = null
    private var inUse = false
    private var kept = 0L
    private var stopLooking: () -> Unit = {}

    /**
     * Whether [model] can never work on this phone, before the user downloads it; null when it can. Reads
     * the library the first time: call it off the main thread.
     */
    fun refusal(model: OwnModel): Refusal? = when {
        !loader.hasLibrary() -> Refusal.NO_LIBRARY
        isTooSmall(memory(), model) -> Refusal.SMALL_PHONE
        else -> null
    }

    /** Begins to listen with [model]; what goes wrong is told as [SpeechEvent.Failed]. */
    fun listen(model: OwnModel, hints: Hints = Hints(), onEvent: (SpeechEvent) -> Unit): Listening {
        val session = Session(model, hints, onEvent)
        synchronized(this) {
            current?.cancel()
            current = session
            session.open() // in here, so that the one cancelled has its turn first
        }
        return session
    }

    /** From ComponentCallbacks2.onTrimMemory: the model goes when the phone needs the memory. */
    fun onTrimMemory(level: Int) {
        if (level != ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && level >= RUNNING_LOW) release()
    }

    /** Frees the model as soon as nobody speaks: it is deleted, or own recognition was turned off. */
    fun release() = worker.post {
        if (inUse) kept = KEEP_MS else unload()
    }

    private fun ensure(wanted: OwnModel): LoadedModel {
        stopLooking()
        loaded?.let { if (model == wanted) return it }
        unload()
        refusal(wanted)?.let { throw Refused(it) }
        if (wanted.files.any { !it.isFile }) throw Refused(Refusal.NO_MODEL)
        val now = memory()
        if (now.short || now.free < wanted.memoryMb) throw Refused(Refusal.NO_MEMORY_NOW)
        return loader.load(wanted).also {
            loaded = it
            model = wanted
        }
    }

    private fun unload() {
        stopLooking()
        stopLooking = {}
        val old = loaded ?: return
        loaded = null
        model = null
        old.release()
    }

    /** Nobody speaks: the model stays for a while. */
    private fun keep() {
        stopLooking() // a listening that was cancelled before it began comes here with the clock still running
        if (loaded == null) return
        if (kept >= KEEP_MS || memory().short) return unload()
        stopLooking = worker.after(LOOK_MS) {
            kept += LOOK_MS
            keep()
        }
    }

    private class Refused(val why: Refusal) : Exception()

    private inner class Session(
        private val wanted: OwnModel,
        private val hints: Hints,
        private val onEvent: (SpeechEvent) -> Unit,
    ) : Listening {
        @Volatile
        private var cancelled = false

        /** Set by [finish], and by the last event: no sound is taken any more. */
        @Volatile
        private var closed = false

        /** Samples that wait for the worker. */
        private val waiting = AtomicInteger()

        // On the worker's thread only.
        private var hearing: Hearing? = null
        private var ended = false

        override fun feed(samples: FloatArray, count: Int) = take(samples.copyOf(count))

        override fun feed(samples: ShortArray, count: Int) = take(FloatArray(count) { samples[it] / 32768f })

        private fun take(samples: FloatArray) {
            if (cancelled || closed) return
            if (waiting.addAndGet(samples.size) > BEHIND) {
                closed = true
                worker.post { end(SpeechEvent.Failed(Refusal.TOO_SLOW)) }
                return
            }
            inTurn {
                waiting.addAndGet(-samples.size)
                hearing?.add(samples)
            }
        }

        override fun finish() {
            if (cancelled || closed) return
            closed = true
            inTurn {
                hearing?.finish()
                end(SpeechEvent.Ended)
            }
        }

        override fun cancel() {
            if (cancelled) return
            cancelled = true
            worker.post { end(null) }
        }

        fun open() = inTurn {
            inUse = true
            kept = 0
            hearing = when (val it = ensure(wanted)) {
                is LiveModel -> LiveHearing(it.open(hints), { cancelled }, ::tell)
                is PauseModel -> PauseHearing(it, hints, { cancelled }, ::tell)
            }
        }

        /**
         * Runs [task] in its turn, unless this listening is over by then. The library may throw anything: that
         * ends the listening, and the keyboard lives on.
         */
        private fun inTurn(task: () -> Unit) = worker.post {
            if (cancelled || ended) return@post
            try {
                task()
            } catch (e: Refused) {
                end(SpeechEvent.Failed(e.why))
            } catch (_: Throwable) {
                // The model may be in any state now: the next time loads it again.
                end(SpeechEvent.Failed(Refusal.BROKEN), broken = true)
            }
        }

        private fun tell(event: SpeechEvent) = answers {
            if (!cancelled) onEvent(event)
        }

        private fun end(last: SpeechEvent?, broken: Boolean = false) {
            if (ended) return
            ended = true
            closed = true
            synchronized(this@OwnSpeech) { if (current === this) current = null }
            hearing?.close()
            hearing = null
            inUse = false
            if (broken) unload() else keep()
            if (last != null) tell(last)
        }
    }

    companion object {
        /** So long without speech is [SpeechEvent.Silence]. */
        const val SILENCE_MS = 5_000L

        /** So much sound may wait, while the model loads or the phone is slow. */
        const val BEHIND_MS = 60_000L
        private const val BEHIND = BEHIND_MS * SAMPLE_RATE / 1000

        /** The model is kept so long after its last use. */
        const val KEEP_MS = 120_000L
        const val LOOK_MS = 10_000L

        /** ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW: deprecated, but older phones send it. */
        private const val RUNNING_LOW = 10

        private fun isTooSmall(memory: Memory, model: OwnModel) = memory.smallPhone || memory.total < model.phoneMb
    }
}
