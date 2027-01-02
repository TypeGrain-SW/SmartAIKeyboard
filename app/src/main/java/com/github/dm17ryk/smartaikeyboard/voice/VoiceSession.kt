package com.github.dm17ryk.smartaikeyboard.voice

/**
 * One time of listening (#946), from the tap on the mic to its end: one recognizer that is started again
 * after every utterance, since Android's listens to one at a time. Each utterance is a segment: its text
 * changes while the user speaks ([Listener.onPartial]) and is told once in the end ([Listener.onSegment]).
 *
 * - It ends by [stop] (what was said is still recognized), by [cancel] (nothing more is told), by an error,
 *   or by silence: no text for about [SILENCE_MS]. Android's recognizers give up after some 5 s, so until then they
 *   are opened again, [QUIET_TRIES] times at most (#1283); the last one may listen on for as long as it does. When such
 *   an opening fails, it ends as by silence. [Listener.onEnd] comes once, except after [cancel].
 * - Words the user has seen are not lost: when an utterance ends in an error or without an answer, its last
 *   partial text is its segment.
 * - After [stop], or when the microphone is taken away, it ends only when the recognizer has nothing more, and waits
 *   for that as long as there is progress. What is ready in the end is told, and that something is missing too
 *   ([SpeechError.CUT_SHORT]). An error that has a reason is told as that reason, before [stop] and after it.
 * - A recognizer may answer late or twice: what does not belong to the utterance going on is let go.
 * - A recognizer whose service went away (error 11) is opened again, once (#1222), and once more after each text: some
 *   services go away at every pause (#1284). So also after each opening for silence.
 * - [mayListen] is asked right before the microphone opens, for every utterance: when it says no, it ends.
 * - [log] gets the engine, the recognizer's name, the language, times, error codes and whether there was sound;
 *   never a text, nor its length.
 */
class VoiceSession(
    private val service: SpeechService,
    private val timer: VoiceTimer,
    private val source: SpeechSource,
    private val language: String,
    private val listener: Listener,
    private val mayListen: () -> Boolean = { true },
    private val recognizer: Recognizer = Recognizer.Phone(),
    private val log: (List<Pair<String, Any?>>) -> Unit = {},
) {
    interface Listener {
        /** The microphone is open. */
        fun onListening()

        /** The microphone is off for a moment: the recognizer is opened again. */
        fun onReopening() = Unit

        /** The microphone is gone; what it heard is still being written. */
        fun onWriting() = Unit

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

    /** When the last text came, or the session began; and how often it was opened again since, for silence only. */
    private var textAt = 0L
    private var quietTries = 0

    /** It is being opened again only because nobody spoke. Once the microphone is open somebody may be speaking. */
    private var isForSilence = false

    /** It was opened again after its service went away, and wrote nothing since. */
    private var reopened = false
    private val soundCheck = SoundCheck()

    /** The recognizer got sound, in any utterance. */
    val sound: Boolean get() = soundCheck.heard

    /** Something of it came back as text. */
    val wrote: Boolean get() = segments > 0


    /** The microphone is off for good: only what it heard is still told. */
    private var isLast = false

    /** Why the microphone went off, when it was not the user: told at the end, after what was still written. */
    private var lost: SpeechError? = null
    private var startedAt = 0L
    private var stopTimer: () -> Unit = {}

    /** Ends the wait for an opening after silence that takes so long that the user is told. */
    private var stopSlowTimer: () -> Unit = {}

    /** Opens the recognizer and listens; once only. */
    fun start() {
        if (state != State.NEW) return
        startedAt = timer.now()
        textAt = startedAt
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
            // Between two utterances the recognizer may have more; before the first one nothing can have been said.
            State.STARTING -> if (segments > 0 && recognition?.hasMore == true) {
                isLast = true
                recognition?.stop()
            } else {
                end(null)
            }
            State.LISTENING -> {
                isLast = true
                state = State.STOPPING
                waitForRest()
                recognition?.stop()
            }
            State.STOPPING, State.ENDED -> Unit
        }
    }

    private fun waitForRest() = restartTimer(recognition?.finalMs ?: FINAL_MS) {
        finishSegment("")
        // A recognizer that does not always tell its end may have had nothing more to say.
        end(lost ?: if (recognition?.tellsItsEnd == true) missing(SpeechError.SERVICE) else null)
    }

    /** How it ends when the rest did not come because of [why]. */
    private fun missing(why: SpeechError): SpeechError? = lost ?: when {
        why == SpeechError.NOTHING_HEARD -> null
        why == SpeechError.SERVICE && segments > 0 && recognition?.tellsItsEnd == true -> SpeechError.CUT_SHORT
        else -> why
    }

    /** Ends at once: nothing more is told, not even [Listener.onEnd]. */
    fun cancel() {
        if (state == State.ENDED) return
        val open = state != State.NEW
        close()
        if (open) logEnd("cancel", null)
    }

    private fun listen() {
        // No microphone opens for what was recorded before it went off.
        if (recognition?.isOnlyWriting != true && !mayListen()) return end(null)
        val mine = ++utterance
        partial = ""
        restartTimer(READY_MS) {
            log(line("no_answer"))
            end(unlessSilent(SpeechError.SERVICE))
        }
        recognition?.start(language, object : SpeechRecognition.Listener {
            private fun current() = mine == utterance && state != State.ENDED

            override fun onReady() {
                if (current()) opened()
            }

            override fun onLevel(db: Float) {
                if (current()) soundCheck.level(db)
            }

            override fun onSpeechBegan() {
                if (!current()) return
                isForSilence = false // also from a recognizer that never says that it is ready
                soundCheck.speechBegan()
            }

            override fun onPartial(text: String) {
                if (!current()) return
                opened() // some recognizers never say that they are ready
                // An empty one after words: the final text is on its way, the words stay until then.
                if (text.isBlank() || text == partial || !current()) return
                partial = text
                written()
                listener.onPartial(text)
            }

            override fun onProgress() {
                if (current() && state == State.STOPPING) waitForRest()
            }

            override fun onMicrophoneLost(code: Int) {
                if (!current()) return
                opened()
                if (state != State.LISTENING) return
                isLast = true
                state = State.STOPPING
                lost = SpeechErrors.of(code)
                log(line("error") + listOf("code" to code, "sound" to sound, "ms" to timer.now() - startedAt))
                waitForRest()
                listener.onWriting()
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
        isForSilence = false
        state = if (isLast) State.STOPPING else State.LISTENING
        busyTries = 0
        stopTimer()
        stopSlowTimer()
        if (isLast) return waitForRest()
        if (segments == 0 || quietTries > 0) log(line("ready") + ("ms" to timer.now() - startedAt))
        listener.onListening()
    }

    private fun heard(text: String) {
        val some = finishSegment(text)
        if (state == State.ENDED) return // cancelled by the one who got the segment
        when {
            isLast -> if (recognition?.hasMore == true) again(0) else end(lost)
            some || mayStillSpeak() -> again(0)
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
        log(line("error") + listOf("code" to code, "sound" to sound, "ms" to timer.now() - startedAt))
        val some = finishSegment("")
        if (state == State.ENDED) return
        when {
            isLast -> if (recognition?.hasMore == true) again(0) else end(missing(error))
            code == SpeechErrors.SERVER_DISCONNECTED && !reopened -> reopen()
            // Nothing understood of the words shown, which are kept: as good as an end of the utterance.
            error == SpeechError.NOTHING_HEARD && (some || mayStillSpeak()) -> again(0)
            error == SpeechError.NOTHING_HEARD && segments > 0 -> end(null)
            else -> end(unlessSilent(error))
        }
    }

    /** [error], or the end by silence when that is why it was being opened. */
    private fun unlessSilent(error: SpeechError) = when {
        !isForSilence -> error
        segments > 0 -> null
        else -> SpeechError.NOTHING_HEARD
    }

    private fun written() {
        textAt = timer.now()
        quietTries = 0
        isForSilence = false
        reopened = false
    }

    /** Nobody spoke, and the recognizer gave up too soon: whether it is opened again, which is counted. */
    private fun mayStillSpeak(): Boolean {
        if (recognition?.waitsInSilence == true || quietTries >= QUIET_TRIES || timer.now() - textAt >= SILENCE_MS) return false
        quietTries++
        isForSilence = true
        reopened = false
        stopSlowTimer()
        stopSlowTimer = timer.after(SLOW_MS) { if (state == State.STARTING) listener.onReopening() }
        return true
    }

    /** The service went away, often because Android restarted it: a new try, which the user need not ask for. */
    private fun reopen() {
        stopSlowTimer()
        reopened = true
        busyTries = 0
        log(line("reopen"))
        recognition?.cancel()
        again(REOPEN_MS)
        listener.onReopening()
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
        written()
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
        stopSlowTimer()
        recognition?.let {
            it.cancel()
            it.close()
        }
        recognition = null
    }

    private fun logEnd(what: String, error: SpeechError?) = log(
        line(what) + listOf(
            "error" to error?.name?.lowercase(), "segments" to segments, "sound" to sound, "ms" to timer.now() - startedAt,
        ),
    )

    private fun line(what: String): List<Pair<String, Any?>> =
        listOf("what" to what, "engine" to source.logName, "recognizer" to recognizer.logName, "lang" to language)

    private fun restartTimer(delayMs: Long, task: () -> Unit) {
        stopTimer()
        stopTimer = timer.after(delayMs, task)
    }

    companion object {
        /** A recognizer that has not opened the microphone by then does not answer. */
        const val READY_MS = 10_000L

        /** How long the final text is waited for after [stop]; the text last shown is taken then. */
        const val FINAL_MS = 3_000L

        /** So long without a text, and the session ends; as [com.github.dm17ryk.smartaikeyboard.voice.own.OwnSpeech.SILENCE_MS]. */
        const val SILENCE_MS = 15_000L
        const val QUIET_TRIES = 2

        /** An opening after silence that takes longer is told, so that nobody speaks to a microphone that is off. */
        const val SLOW_MS = 500L

        /** A busy recognizer is asked again this many times, [BUSY_MS] apart. */
        const val BUSY_TRIES = 3
        const val BUSY_MS = 250L

        /** Before a recognizer that went away is opened again: its service needs a moment to start. */
        const val REOPEN_MS = 500L
    }
}
