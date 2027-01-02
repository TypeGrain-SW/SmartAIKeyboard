package com.github.dm17ryk.smartaikeyboard.voice.own

import android.content.ComponentCallbacks2
import java.util.concurrent.atomic.AtomicInteger

/**
 * Typegrain's own speech recognition (#998): sound in, [SpeechEvent]s out, all on the phone. It knows
 * nothing of the microphone, the keyboard or the settings.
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
    /** What is wrong with a model's files; asked before each load. */
    private val check: (OwnModel) -> Refusal? = { model -> if (model.files.all { it.isFile }) null else Refusal.NO_MODEL },
    /** For a try on a phone: hears what each listening took. */
    private val meter: RunMeter? = null,
    /** A clock that only goes on, in ns: how long the work takes ([Pace]). */
    private val nanos: () -> Long = System::nanoTime,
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
    private var inUse: Session? = null
    private var kept = 0L

    /** By the model's name. */
    private val paces = mutableMapOf<String, Pace>()
    private var stopLooking: () -> Unit = {}

    /**
     * Whether [model] can never work on this phone, before the user downloads it; null when it can. Reads
     * the library the first time: call it off the main thread.
     */
    fun refusal(model: OwnModel): Refusal? = when {
        !loader.hasLibrary(model) -> Refusal.NO_LIBRARY
        isTooSmall(memory(), model) -> Refusal.SMALL_PHONE
        else -> null
    }

    /** Begins to listen with [model] to [language] ("ru"), one of its own; what goes wrong is told as [SpeechEvent.Failed]. */
    fun listen(model: OwnModel, hints: Hints = Hints(), language: String = "", onEvent: (SpeechEvent) -> Unit): Listening {
        val session = Session(model, hints, language, onEvent)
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

    /** Frees the model as soon as nobody speaks: memory is short, or own recognition was turned off. */
    fun release() = worker.post {
        if (inUse != null) kept = KEEP_MS else unload()
    }

    /**
     * Frees the model now, then runs [done] in the same turn of the worker, so that no model is loaded beside it: the
     * files are about to go (#999). Who listens is told [Refusal.NO_MODEL].
     */
    fun free(done: () -> Unit) = worker.post {
        inUse?.lose()
        synchronized(this) { current }?.lose() // asked for, and not begun yet
        unload()
        done()
    }

    private fun ensure(wanted: OwnModel, times: Times?): LoadedModel {
        stopLooking()
        loaded?.let { if (model == wanted) return it }
        unload()
        refusal(wanted)?.let { throw Refused(it) }
        val now = memory()
        if (now.short || now.free < wanted.memoryMb) throw Refused(Refusal.NO_MEMORY_NOW)
        val began = meter?.now() ?: 0
        check(wanted)?.let { throw Refused(it) }
        val checked = meter?.now() ?: 0
        val before = meter?.memoryMb()
        val loading = meter?.now() ?: 0
        return loader.load(wanted).also {
            loaded = it
            model = wanted
            if (meter != null) times?.loaded(checked - began, meter.now() - loading, before)
        }
    }

    private fun unload() {
        stopLooking()
        stopLooking = {}
        val old = loaded ?: return
        loaded = null
        model = null
        old.release()
        meter?.let { it.unloaded(it.memoryMb()) }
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

    /** Adds up what one listening took; made only when there is a [meter]. */
    private class Times(private val meter: RunMeter) {
        private var checkMs: Long? = null
        private var loadMs: Long? = null
        private var before: Long? = null
        private var samples = 0L
        private var work = 0L
        private var longest = 0L
        private var last: Long? = null

        fun loaded(checkMs: Long, loadMs: Long, before: Long?) {
            this.checkMs = checkMs
            this.loadMs = loadMs
            this.before = before
        }

        fun add(count: Int, since: Long) {
            val took = meter.now() - since
            samples += count
            work += took
            longest = maxOf(longest, took)
        }

        /** The last text is told; [stopped] is when the user was done. */
        fun finished(since: Long, stopped: Long) {
            add(0, since)
            last = meter.now() - stopped
        }

        fun tell(model: String, end: String, way: String) = meter.ran(
            RunNumbers(model, end, checkMs, loadMs, samples * 1000 / SAMPLE_RATE, work, longest, last, before, meter.memoryMb(), way),
        )
    }

    private inner class Session(
        private val wanted: OwnModel,
        private val hints: Hints,
        private val language: String,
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
        private val times = meter?.let { Times(it) }

        /** As in [RunNumbers.way]. */
        private var way = "pause"

        /** Nobody spoke for a while: the caller ends it then. */
        private var isQuiet = false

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
                val since = meter?.now() ?: 0
                hearing?.add(samples)
                times?.add(samples.size, since)
            }
        }

        override fun finish() {
            if (cancelled || closed) return
            closed = true
            val stopped = meter?.now() ?: 0
            inTurn {
                val since = meter?.now() ?: 0
                hearing?.finish()
                times?.finished(since, stopped)
                end(SpeechEvent.Ended)
            }
        }

        override fun cancel() {
            if (cancelled) return
            cancelled = true
            worker.post { end(null) }
        }

        /** On the worker's thread. */
        fun lose() = end(SpeechEvent.Failed(Refusal.NO_MODEL))

        fun open() = inTurn {
            inUse = this
            kept = 0
            val model = ensure(wanted, times)
            hearing = if (model is LiveModel && wanted.kind == OwnModel.Kind.LIVE) live(model) else afterPauses(model)
        }

        private fun live(model: LiveModel): Hearing {
            val pace = paces.getOrPut(wanted.name) { Pace(nanos) }
            val slow = {
                way = "slow"
                afterPauses(model)
            }
            if (pace.isTooSlow) return slow()
            way = "live"
            return LiveHearing(hints, { model.open(language, hints) }, { cancelled }, pace, { waiting.get() > FAR_BEHIND }, slow, model.detector, ::isWaiting, ::tell)
        }

        private fun afterPauses(model: LoadedModel) = when (model) {
            is PauseModel -> PauseHearing(model, language, hints, { cancelled }, ::isWaiting, ::tell, if (model is LiveModel) null else Unheard())
        }

        /** More sound is there than the block or two on their way. */
        private fun isWaiting() = waiting.get() > A_LITTLE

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

        private fun tell(event: SpeechEvent) {
            isQuiet = event == SpeechEvent.Silence
            answers { if (!cancelled) onEvent(event) }
        }

        private fun end(last: SpeechEvent?, broken: Boolean = false) {
            if (ended) return
            ended = true
            closed = true
            synchronized(this@OwnSpeech) { if (current === this) current = null }
            hearing?.close()
            hearing = null
            if (inUse === this) inUse = null
            times?.tell(
                wanted.name,
                when (last) {
                    null -> if (isQuiet) "silence" else "cancel"
                    is SpeechEvent.Failed -> last.why.name.lowercase()
                    else -> "ended"
                },
                way,
            )
            if (broken) unload() else keep()
            if (last != null) tell(last)
        }
    }

    companion object {
        /** So long without speech is [SpeechEvent.Silence]: people think of the next sentence for longer than 5 s (#1283). */
        const val SILENCE_MS = 15_000L

        /** So long nothing but zeros, as from a microphone that another app has, is it too. */
        const val DEAD_MS = 5_000L

        /** So long speech is heard and no new text comes of it (a TV): [SpeechEvent.Silence] too (#1222). */
        const val NO_TEXT_MS = 20_000L

        /** So much sound may wait, while the model loads or the phone is slow. */
        const val BEHIND_MS = 60_000L
        private const val BEHIND = BEHIND_MS * SAMPLE_RATE / 1000

        /** So much may wait before live text that is too slow is cut in the middle of a piece. */
        private const val FAR_BEHIND = 15 * SAMPLE_RATE

        private const val A_LITTLE = SAMPLE_RATE / 2

        /** The model is kept so long after its last use. */
        const val KEEP_MS = 120_000L
        const val LOOK_MS = 10_000L

        /** ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW: deprecated, but older phones send it. */
        private const val RUNNING_LOW = 10

        internal fun isTooSmall(memory: Memory, model: OwnModel) =
            memory.smallPhone && !model.isLight || memory.total < model.phoneMb
    }
}
