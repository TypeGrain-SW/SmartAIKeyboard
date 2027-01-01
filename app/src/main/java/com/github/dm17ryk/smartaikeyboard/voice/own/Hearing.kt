package com.github.dm17ryk.smartaikeyboard.voice.own

/** From sound to events for one time of listening, on the worker's thread. */
internal interface Hearing {
    fun add(samples: FloatArray)

    /** No more sound comes: tells what is left. */
    fun finish()

    fun close()
}

/** Counts the sound without speech and tells [SpeechEvent.Silence] once. */
private class Quiet(private val tell: (SpeechEvent) -> Unit) {
    private var samples = 0L

    fun speech() {
        samples = 0
    }

    fun add(count: Int) {
        val before = samples
        samples += count
        if (before < LIMIT && samples >= LIMIT) tell(SpeechEvent.Silence)
    }

    private companion object {
        const val LIMIT = OwnSpeech.SILENCE_MS * SAMPLE_RATE / 1000
    }
}

/**
 * Whether the phone is fast enough for live text with a model: the work it took per second of speech, over each
 * [SPAN_MS] of it, in one listening or several. Two such spans in a row above [MOST] are too slow; one alone may be
 * another app that had just begun. After [REST_MS] it is tried again, as the phone may have been busy or hot. It is
 * kept in memory only.
 */
internal class Pace(private val nanos: () -> Long) {
    private var samples = 0L
    private var work = 0L
    private var slowSpans = 0
    private var slowSince: Long? = null

    val isTooSlow get() = slowSince?.let { nanos() - it < REST_MS * 1_000_000 } ?: false

    fun <T> measure(count: Int, task: () -> T): T {
        val since = nanos()
        val done = task()
        add(count, nanos() - since)
        return done
    }

    private fun add(count: Int, took: Long) {
        samples += count
        work += took
        if (samples < SPAN_MS * SAMPLE_RATE / 1000) return
        slowSpans = if (work > MOST * samples * 1_000_000_000 / SAMPLE_RATE) slowSpans + 1 else 0
        samples = 0
        work = 0
        if (slowSpans < 2) return
        slowSpans = 0
        slowSince = nanos()
    }

    companion object {
        const val SPAN_MS = 5_000L
        const val REST_MS = 30 * 60_000L

        /** Above this, the text falls behind with the least other work. Measured on a fast phone: 0.35 to 0.57. */
        const val MOST = 0.9
    }
}

/**
 * Live text. On a phone that is too slow for it, [slow] makes the hearing that goes on after the next pause, with text
 * after each pause; when so much sound waits that the text is far [isBehind], the piece is cut there instead.
 */
internal class LiveHearing(
    private val stream: LiveStream,
    hints: Hints,
    /** Whether nobody waits for the text any more. */
    private val isOver: () -> Boolean,
    private val pace: Pace,
    private val isBehind: () -> Boolean,
    private val slow: () -> Hearing,
    private val tell: (SpeechEvent) -> Unit,
) : Hearing {
    private val own = SoundAlikes(hints)
    private var instead: Hearing? = null
    private val blocks = Blocks(STEP)
    private val level = RunningLevel()
    private val quiet = Quiet(tell)
    private var text = ""

    override fun add(samples: FloatArray) = blocks.add(samples, ::hear)

    private fun hear(block: FloatArray) {
        if (isOver()) return
        instead?.let { return it.add(block) }
        val sound = level.next(block)
        // Silence is little work, and would hide how much speech takes.
        show(if (text.isEmpty()) stream.accept(sound) else pace.measure(block.size) { stream.accept(sound) })
        if (text.isEmpty()) quiet.add(block.size) else quiet.speech()
        if (stream.isPause()) {
            end()
            if (pace.isTooSlow) goOnSlowly()
        } else if (pace.isTooSlow && isBehind()) {
            show(stream.finish())
            end()
            goOnSlowly()
        }
    }

    private fun goOnSlowly() {
        if (isOver()) return
        stream.release()
        instead = slow()
    }

    private fun show(now: String) {
        // A model may take its words back for a moment: those shown stay until it has others.
        if (now.isBlank() || now == text) return
        if (text.isEmpty()) tell(SpeechEvent.Began)
        text = now
        tell(SpeechEvent.Live(now))
    }

    private fun end() {
        val said = text
        text = ""
        stream.next()
        if (said.isNotEmpty()) tell(SpeechEvent.Final(own.fix(said)))
    }

    override fun finish() {
        blocks.rest(::hear)
        instead?.let { return it.finish() }
        if (isOver()) return
        show(stream.finish())
        end()
    }

    override fun close() = instead?.close() ?: stream.release()

    private companion object {
        /** 0.1 s, as measured. */
        const val STEP = SAMPLE_RATE / 10
    }
}

internal class PauseHearing(
    private val model: PauseModel,
    private val language: String,
    private val hints: Hints,
    /** Whether nobody waits for the text any more: a piece takes a second or more to recognize. */
    private val isOver: () -> Boolean,
    private val tell: (SpeechEvent) -> Unit,
) : Hearing {
    private val blocks = Blocks(SpeechDetector.WINDOW)
    private val lowCut = LowCut()
    private val own = SoundAlikes(hints)
    private val quiet = Quiet(tell)
    private val pieces = Pieces(model.detector, began = { tell(SpeechEvent.Began) }, piece = ::recognize)

    init {
        model.detector.reset()
    }

    override fun add(samples: FloatArray) = blocks.add(lowCut.next(samples), ::hear)

    private fun hear(window: FloatArray) {
        if (isOver()) return
        pieces.add(window)
        if (pieces.speaking) quiet.speech() else quiet.add(window.size)
    }

    private fun recognize(piece: FloatArray) {
        if (isOver()) return
        tell(SpeechEvent.Final(own.fix(model.recognize(Level.whole(piece), language, hints).trim())))
    }

    override fun finish() {
        blocks.rest(::hear)
        pieces.finish()
    }

    override fun close() = Unit
}
