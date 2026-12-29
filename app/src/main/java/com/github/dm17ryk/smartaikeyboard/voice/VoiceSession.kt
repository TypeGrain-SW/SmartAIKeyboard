package com.github.dm17ryk.smartaikeyboard.voice

/**
 * One time of listening (#946), from the tap on the mic to its end: one recognizer that is started again
 * after every utterance, since Android's listens to one at a time. Each utterance is a segment: its text
 * changes while the user speaks ([Listener.onPartial]) and is told once in the end ([Listener.onSegment]).
 *
 * - It ends by [stop] (what was said is still recognized), by [cancel] (nothing more is told), by an error,
 *   or by silence: an utterance in which nothing was heard. [Listener.onEnd] comes once, except after [cancel].
 * - Words the user has seen are not lost: when an utterance ends in an error or without an answer, its last
 *   partial text is its segment.
 * - A recognizer may answer late or twice: what does not belong to the utterance going on is let go.
 * - [mayListen] is asked right before the microphone opens, for every utterance: when it says no, it ends.
 * - [log] gets the engine, the language, times and error codes; never a text, nor its length.
 */
class VoiceSession(
    private val service: SpeechService,
    private val timer: VoiceTimer,
    private val source: SpeechSource,
    private val language: String,
    private val listener: Listener,
    private val mayListen: () -> Boolean = { true },
    private val log: (List<Pair<String, Any?>>) -> Unit = {},
) {
    interface Listener {
        /** The microphone is open. */
        fun onListening()

        /** The segment being spoken, as understood so far. */
        fun onPartial(text: String)

        /** A segment is complete. */
        fun onSegment(text: String)

        /** Listening is over; [error] is null when [stop] or silence after some text ended it. */
        fun onEnd(error: SpeechError?)
    }

    private enum class State { NEW, STARTING, LISTENING, STOPPING, ENDED }

    private var state = State.NEW
    private var recognition: SpeechRecognition? = null

    /** The utterance going on; the answers of any other one are let go. */
    private var utterance = 0
    private var partial = ""
    private var segments = 0
    private var busyTries = 0
    private var startedAt = 0L
    private var stopTimer: () -> Unit = {}

    /** Opens the recognizer and listens; once only. */
    fun start() {
        if (state != State.NEW) return
        startedAt = timer.now()
        state = State.STARTING
        if (!mayListen()) return end(null)
        val opened = service.open(source)
        if (opened == null) return end(SpeechError.NO_RECOGNIZER)
        recognition = opened
        listen()
    }

    /** The user is done: what was said so far is still recognized, then the session ends. */
    fun stop() {
        when (state) {
            State.NEW -> state = State.ENDED
            State.STARTING -> end(null) // nothing can have been said yet
            State.LISTENING -> {
                state = State.STOPPING
                restartTimer(recognition?.finalMs ?: FINAL_MS) {
                    finishSegment("")
                    end(null)
                }
                recognition?.stop()
            }
            State.STOPPING, State.ENDED -> Unit
        }
    }

    /** Ends at once: nothing more is told, not even [Listener.onEnd]. */
    fun cancel() {
        if (state == State.ENDED) return
        val open = state != State.NEW
        close()
        if (open) logEnd("cancel", null)
    }

    private fun listen() {
        if (!mayListen()) return end(null)
        val mine = ++utterance
        partial = ""
        restartTimer(READY_MS) {
            log(listOf("what" to "no_answer", "engine" to source.logName, "lang" to language))
            end(SpeechError.SERVICE)
        }
        recognition?.start(language, object : SpeechRecognition.Listener {
            private fun current() = mine == utterance && state != State.ENDED

            override fun onReady() {
                if (current()) opened()
            }

            override fun onPartial(text: String) {
                if (!current()) return
                opened() // some recognizers never say that they are ready
                // An empty one after words: the final text is on its way, the words stay until then.
                if (text.isBlank() || text == partial || !current()) return
                partial = text
                listener.onPartial(text)
            }

            override fun onFinal(text: String) {
                if (current()) heard(text)
            }

            override fun onError(code: Int) {
                if (current()) failed(code)
            }
        })
    }

    private fun opened() {
        if (state != State.STARTING) return
        state = State.LISTENING
        busyTries = 0
        stopTimer()
        if (segments == 0) log(listOf("what" to "ready", "engine" to source.logName, "lang" to language, "ms" to timer.now() - startedAt))
        listener.onListening()
    }

    private fun heard(text: String) {
        val stopping = state == State.STOPPING
        val some = finishSegment(text)
        if (state == State.ENDED) return // cancelled by the one who got the segment
        when {
            stopping || state == State.STOPPING -> end(null)
            some -> again(0)
            else -> end(if (segments == 0) SpeechError.NOTHING_HEARD else null)
        }
    }

    private fun failed(code: Int) {
        val error = SpeechErrors.of(code)
        // Still busy with the utterance before, or with the one of the panel opened a moment ago: soon free.
        if (state == State.STARTING && code == SpeechErrors.RECOGNIZER_BUSY && busyTries < BUSY_TRIES) {
            busyTries++
            recognition?.cancel()
            return again(BUSY_MS)
        }
        log(listOf("what" to "error", "engine" to source.logName, "lang" to language, "code" to code, "ms" to timer.now() - startedAt))
        val stopping = state == State.STOPPING
        val some = finishSegment("")
        if (state == State.ENDED) return
        when {
            stopping || state == State.STOPPING -> end(null)
            // Nothing understood of the words shown, which are kept: as good as an end of the utterance.
            error == SpeechError.NOTHING_HEARD && some -> again(0)
            error == SpeechError.NOTHING_HEARD && segments > 0 -> end(null)
            else -> end(error)
        }
    }

    /** Listens to the next utterance after [delayMs], out of the recognizer's own call. */
    private fun again(delayMs: Long) {
        utterance++ // a second answer to the one that just ended is let go
        state = State.STARTING
        restartTimer(delayMs, ::listen)
    }

    /** Tells the segment as [text], or as last shown when the recognizer has nothing better; false when there is none. */
    private fun finishSegment(text: String): Boolean {
        val said = text.ifBlank { partial }
        partial = ""
        utterance++
        if (said.isBlank()) return false
        segments++
        listener.onSegment(said)
        return true
    }

    private fun end(error: SpeechError?) {
        if (state == State.ENDED) return
        close()
        logEnd("end", error)
        listener.onEnd(error)
    }

    private fun close() {
        state = State.ENDED
        utterance++
        partial = ""
        stopTimer()
        recognition?.let {
            it.cancel()
            it.close()
        }
        recognition = null
    }

    private fun logEnd(what: String, error: SpeechError?) = log(
        listOf(
            "what" to what, "engine" to source.logName, "lang" to language, "error" to error?.name?.lowercase(),
            "segments" to segments, "ms" to timer.now() - startedAt,
        ),
    )

    private fun restartTimer(delayMs: Long, task: () -> Unit) {
        stopTimer()
        stopTimer = timer.after(delayMs, task)
    }

    companion object {
        /** A recognizer that has not opened the microphone by then does not answer. */
        const val READY_MS = 10_000L

        /** How long the final text is waited for after [stop]; the text last shown is taken then. */
        const val FINAL_MS = 3_000L

        /** A busy recognizer is asked again this many times, [BUSY_MS] apart. */
        const val BUSY_TRIES = 3
        const val BUSY_MS = 250L
    }
}
