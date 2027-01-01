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

internal class LiveHearing(
    private val stream: LiveStream,
    /** Whether nobody waits for the text any more. */
    private val isOver: () -> Boolean,
    private val tell: (SpeechEvent) -> Unit,
) : Hearing {
    private val blocks = Blocks(STEP)
    private val level = RunningLevel()
    private val quiet = Quiet(tell)
    private var text = ""

    override fun add(samples: FloatArray) = blocks.add(samples, ::hear)

    private fun hear(block: FloatArray) {
        if (isOver()) return
        show(stream.accept(level.next(block)))
        if (text.isEmpty()) quiet.add(block.size) else quiet.speech()
        if (stream.isPause()) end()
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
        if (said.isNotEmpty()) tell(SpeechEvent.Final(said))
    }

    override fun finish() {
        blocks.rest(::hear)
        // The model tells the last words only after some silence. A pause it finds there ends the piece.
        repeat(TAIL_STEPS) { if (!isOver()) show(stream.accept(FloatArray(STEP))) }
        end()
    }

    override fun close() = stream.release()

    private companion object {
        /** 0.1 s, as measured. */
        const val STEP = SAMPLE_RATE / 10
        const val TAIL_STEPS = 15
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
    private val own = SoundAlikes(hints)
    private val quiet = Quiet(tell)
    private val pieces = Pieces(model.detector, began = { tell(SpeechEvent.Began) }, piece = ::recognize)

    init {
        model.detector.reset()
    }

    override fun add(samples: FloatArray) = blocks.add(samples, ::hear)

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
