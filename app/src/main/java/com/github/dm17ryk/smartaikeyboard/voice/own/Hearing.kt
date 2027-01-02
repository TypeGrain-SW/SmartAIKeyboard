package com.github.dm17ryk.smartaikeyboard.voice.own

/** From sound to events for one time of listening, on the worker's thread. */
internal interface Hearing {
    fun add(samples: FloatArray)

    /** No more sound comes: tells what is left. */
    fun finish()

    fun close()
}

/**
 * Counts the sound without speech, and the sound without a new text, and tells [SpeechEvent.Silence] once when
 * either is too long; not while more sound [isWaiting], which may be speech, and not when somebody may just have begun
 * to speak: the detector and the models need a moment for that, so the end waits [HOLD] then (#1283).
 */
private class Quiet(private val isWaiting: () -> Boolean, private val tell: (SpeechEvent) -> Unit) {
    /** Samples since the last speech. */
    private var silent = 0L
    private var textless = 0L
    private var zeros = 0L
    private var isTold = false
    private val rise = Rise()

    /** [silent] when the end began to wait; null when it does not. */
    private var heldAt: Long? = null

    /** More [sound] is heard, as it came from the microphone. */
    fun add(sound: FloatArray, isSpeech: Boolean) {
        silent = if (isSpeech) 0 else silent + sound.size
        textless += sound.size
        zeros = if (Level.peak(sound) < ZERO) zeros + sound.size else 0
        if (isSpeech) heldAt = null
        rise.add(sound)
    }

    /** There is a new text. */
    fun text() {
        textless = 0
    }

    /** Somebody spoke until [ago] samples before now, though the detector was not sure of it. */
    fun spoke(ago: Long) {
        silent = minOf(silent, ago)
        heldAt = null
    }

    /**
     * [canEnd]: no piece is being collected whose text may still come. [last] is told before, and may take a second:
     * what was said meanwhile is heard first. It answers whether somebody spoke until now, who may go on.
     */
    fun check(canEnd: Boolean, last: () -> Boolean) {
        val isDead = minOf(silent, zeros) >= DEAD
        val isTextless = canEnd && textless >= NO_TEXT
        if (silent < SILENCE && !isDead && !isTextless) {
            if (textless < NO_TEXT) isTold = false
            return
        }
        if (isTold || isWaiting()) return
        if (!isDead && !isTextless && isHeld()) return
        val isSpeaking = last() && silent < SILENCE
        if (isSpeaking || isWaiting()) return
        isTold = true
        tell(SpeechEvent.Silence)
    }

    private fun isHeld(): Boolean {
        val since = heldAt ?: silent.also { if (rise.isNow()) heldAt = it else return false }
        return silent - since < HOLD
    }

    private companion object {
        const val SILENCE = OwnSpeech.SILENCE_MS * SAMPLE_RATE / 1000
        const val DEAD = OwnSpeech.DEAD_MS * SAMPLE_RATE / 1000
        const val HOLD = 2L * SAMPLE_RATE

        /** Half a step of the microphone's 16 bits. */
        const val ZERO = 1f / 65_536
        const val NO_TEXT = OwnSpeech.NO_TEXT_MS * SAMPLE_RATE / 1000
    }
}

/** Hears speech that no text stands for yet, as a live model needs a second or two of it before its first words (#1222). */
private class Ear(private val detector: SpeechDetector) {
    private val blocks = Blocks(SpeechDetector.WINDOW)
    private var inRow = 0

    init {
        detector.reset()
    }

    /** Whether there is speech in [sound], or what may be the begin of it; the same certainty as for [Pieces]. */
    fun hears(sound: FloatArray): Boolean {
        var heard = false
        blocks.add(sound) {
            inRow = if (detector.speech(it) >= Pieces.SPEECH) inRow + 1 else 0
            if (inRow >= Pieces.BEGIN) heard = true
        }
        return heard || inRow > 0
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
    private val hints: Hints,
    private val open: () -> LiveStream,
    /** Whether nobody waits for the text any more. */
    private val isOver: () -> Boolean,
    private val pace: Pace,
    private val isBehind: () -> Boolean,
    private val slow: () -> Hearing,
    private val detector: SpeechDetector,
    isWaiting: () -> Boolean,
    private val tell: (SpeechEvent) -> Unit,
) : Hearing {
    private val own = SoundAlikes(hints)

    /** The user's words that [stream] was opened with. */
    private var words = hints.words
    private var stream = open()

    /** [stream] gave its last text, and takes no more sound. */
    private var isFinished = false
    private var instead: Hearing? = null
    private val blocks = Blocks(STEP)
    private val level = RunningLevel()
    private val quiet = Quiet(isWaiting, tell)
    private var ear = Ear(detector)

    /** The last sound was speech, or the begin of it. */
    private var isSpeech = false
    private var text = ""

    override fun add(samples: FloatArray) = blocks.add(samples, ::hear)

    private fun hear(block: FloatArray) {
        if (isOver()) return
        instead?.let { return it.add(block) }
        // A stream cannot forget a word that the user blocked: another takes over between two pieces (#1222).
        if (isFinished || text.isEmpty() && !isSpeech && hints.words !== words) renew()
        val sound = level.next(block)
        // Silence is little work, and would hide how much speech takes.
        show(if (text.isEmpty()) stream.accept(sound) else pace.measure(block.size) { stream.accept(sound) })
        // Only while there is no text: the detector is a little more work.
        isSpeech = text.isNotEmpty() || ear.hears(sound)
        quiet.add(block, isSpeech)
        // The words shown so far are a text before the listening ends. Sound may still come: Stop can be faster.
        quiet.check(canEnd = true) {
            if (text.isNotEmpty()) {
                show(stream.finish())
                end()
                isFinished = true
            }
            false
        }
        if (isFinished) return
        if (stream.isPause()) {
            end()
            if (pace.isTooSlow) goOnSlowly()
        } else if (pace.isTooSlow && isBehind()) {
            show(stream.finish())
            end()
            goOnSlowly()
        }
    }

    private fun renew() {
        val now = hints.words
        val old = stream
        stream = open()
        words = now
        isFinished = false
        old.release()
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
        quiet.text()
        tell(SpeechEvent.Live(now))
    }

    private fun end() {
        val said = text
        text = ""
        stream.next()
        ear = Ear(detector) // it heard nothing of the piece
        if (said.isNotEmpty()) tell(SpeechEvent.Final(own.fix(said)))
    }

    override fun finish() {
        blocks.rest(::hear)
        instead?.let { return it.finish() }
        if (isOver() || isFinished) return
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
    private val isWaiting: () -> Boolean,
    private val tell: (SpeechEvent) -> Unit,
    /** The sound to ask the model about before nothing was heard; null when it is not asked. */
    private var unheard: Unheard? = null,
) : Hearing {
    private val blocks = Blocks(SpeechDetector.WINDOW)
    private val own = SoundAlikes(hints)
    private val quiet = Quiet(isWaiting, tell)

    /** The piece just recognized gave no text. */
    private var isBlank = false

    /** Windows heard, and how many of them [unheard] was given. */
    private var heard = 0
    private var kept = 0

    /** The question at the end was asked and not believed, and no text came since: that end asks no more. */
    private var isEndRefused = false

    /** The piece being recognized is the rest at the end of a listening, cut before its time. */
    private var isRest = false
    private val pieces = Pieces(model.detector, began = { tell(SpeechEvent.Began) }, piece = ::recognize)

    init {
        model.detector.reset()
    }

    override fun add(samples: FloatArray) = blocks.add(samples, ::hear)

    private fun hear(window: FloatArray) {
        if (isOver()) return
        heard++
        pieces.add(window)
        unheard?.add(window, pieces.chance)
        kept = heard
        // Sound that is likely speech does not end the listening as silence does: it may be in the middle of a sentence.
        quiet.add(window, pieces.speaking || unheard?.isLikely == true)
        // The text of a thin sentence does not wait until the listening ends.
        if (unheard?.isDue == true && !isWaiting()) askAgain()
        // A piece being collected may be long speech whose text comes at its end.
        quiet.check(canEnd = !pieces.speaking || isBlank, last = ::lastText)
        // While sound waits the listening cannot end: then it may as soon as that is heard.
        if (!isWaiting()) isBlank = false
    }

    private fun recognize(piece: FloatArray) {
        if (isOver()) return
        val thin = unheard?.takeIf { it.isThinVoice }
        val text = (if (thin == null) textOf(piece) else thinText(thin, piece)).takeIf { !isRest || Unheard.isBelieved(it) }.orEmpty()
        isBlank = text.isEmpty()
        // The sound of a blank one is kept: a knock, or a bit of speech that the detector is not sure of.
        if (!isBlank) {
            if (thin == null) unheard?.drop()
            written()
        }
        tell(SpeechEvent.Final(text))
    }

    /**
     * The text of [piece] and of the sound before it that gave none yet: a thin voice was sure for a moment only. Both
     * in one, or the sound before it first when that is too long for the model. What gave a text is not kept, and what
     * follows is.
     */
    private fun thinText(thin: Unheard, piece: FloatArray): String {
        val size = piece.size / SpeechDetector.WINDOW
        val first = kept - thin.size
        val before = (heard - pieces.waiting - size - first).coerceIn(0, thin.size)
        val text = if (before + size <= Pieces.MAX) {
            textOf(thin.sound(0, before) + piece)
        } else {
            for (at in 0 until before step Pieces.MAX) {
                val part = textOf(thin.sound(at, minOf(Pieces.MAX, before - at)))
                if (!Unheard.isBelieved(part)) continue
                written()
                tell(SpeechEvent.Final(part))
            }
            thin.forget(before)
            textOf(piece)
        }
        if (text.isNotEmpty()) thin.forget((heard - pieces.waiting - kept + thin.size).coerceIn(0, thin.size))
        return text
    }

    private fun written() {
        isEndRefused = false
        quiet.text()
    }

    private fun textOf(sound: FloatArray) = own.fix(model.recognize(Level.whole(sound), language, hints).trim())

    /**
     * The listening may end: what is left of it. Whether that is a text. The model writes a word or two into a short rest
     * of noise, so that is not believed there; the question after it has the same sound.
     */
    private fun lastText(): Boolean {
        if (pieces.speaking) {
            isRest = true
            pieces.finish()
            isRest = false
            if (!isBlank) return true
        }
        // What came while the model took its time over that question is no reason for the next one.
        return !isEndRefused && askAgain(isEnd = true)
    }

    /**
     * Nothing was heard: the model may understand what the detector was not sure of (#1276). Whether it did: then this
     * thin voice is a voice, and what it says from now on is kept for another question.
     */
    private fun askAgain(isEnd: Boolean = false): Boolean {
        if (isOver()) return false
        val ago = unheard?.still ?: 0
        val text = textOf(unheard?.take() ?: return false)
        if (!Unheard.isBelieved(text)) {
            isEndRefused = isEnd
            return false
        }
        unheard = Unheard(isThinVoice = true)
        pieces.forget()
        written()
        quiet.spoke(ago)
        tell(SpeechEvent.Began)
        tell(SpeechEvent.Final(text))
        return true
    }

    override fun finish() {
        blocks.rest(::hear)
        pieces.finish()
        askAgain()
    }

    override fun close() {
        unheard?.drop()
    }

    companion object {
        /** So long without speech, in samples, and what the detector was not sure of is asked about. */
        const val ASK = 5L * SAMPLE_RATE
    }
}
