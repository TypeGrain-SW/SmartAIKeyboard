package com.github.dm17ryk.smartaikeyboard.voice.own

/**
 * Cuts the sound into pieces of speech at the speaker's pauses, by the answers of a [SpeechDetector].
 *
 * A piece has some sound before and after the speech, as a detector is late at soft sounds. Speech without a
 * pause is cut after [MAX] windows at its quietest place near the end: the models know pieces of up to
 * about 25 seconds, and the user should not wait longer for the text. Nothing is lost at such a cut.
 */
internal class Pieces(
    private val detector: SpeechDetector,
    private val began: () -> Unit,
    /** A piece, as it came from the microphone. */
    private val piece: (FloatArray) -> Unit,
) {
    private val level = RunningLevel(SOFTEST)
    private val windows = ArrayDeque<FloatArray>()
    private val chances = ArrayDeque<Float>()

    /** Windows of speech in a row, before the piece has begun. */
    private var speech = 0
    private var quiet = 0

    var speaking = false
        private set

    /** Windows kept for the next piece. */
    val waiting get() = windows.size

    /** What the detector said of the last window. */
    var chance = 0f
        private set

    fun add(window: FloatArray) {
        chance = detector.speech(level.next(window))
        windows += window
        chances += chance
        if (speaking) goOn(chance) else wait(chance)
    }

    private fun wait(chance: Float) {
        speech = if (chance >= SPEECH) speech + 1 else 0
        if (speech >= BEGIN) return begin()
        while (windows.size > BEFORE + speech) drop(1)
    }

    private fun begin() {
        speaking = true
        speech = 0
        quiet = 0
        began()
    }

    private fun goOn(chance: Float) {
        quiet = if (chance < SILENCE) quiet + 1 else 0
        if (quiet >= PAUSE) {
            end(windows.size - (PAUSE - AFTER), PAUSE - AFTER)
        } else if (windows.size >= MAX) {
            val last = windows.size - quiet
            // The least speech; of several such places the last one.
            val cut = (windows.size - LOOK_BACK until windows.size).minWith(compareBy({ chances[it] }, { -it })) + 1
            end(cut, windows.size - cut)
            if (cut < last) begin()
        }
    }

    /** The first [size] windows are a piece; the last [keep] stay for the next one. */
    private fun end(size: Int, keep: Int) {
        val whole = FloatArray(size * SpeechDetector.WINDOW)
        for (i in 0 until size) windows[i].copyInto(whole, i * SpeechDetector.WINDOW)
        drop(windows.size - keep)
        speaking = false
        speech = 0
        piece(whole)
    }

    /** No more sound comes: speech that has begun is a piece. */
    fun finish() {
        if (speaking) end(windows.size, 0)
    }

    /** What was heard so far is a text already: the next piece begins after it. */
    fun forget() {
        windows.clear()
        chances.clear()
        speech = 0
    }

    private fun drop(count: Int) = repeat(count) {
        windows.removeFirst()
        chances.removeFirst()
    }

    companion object {
        const val SPEECH = 0.5f
        private const val SILENCE = 0.15f

        /**
         * The detector's sound is made at most 2.5 times louder. It hears soft speech by itself; but a silent room made
         * as loud as speech is what it gets used to, and then it misses the speech that comes (#1293).
         */
        private const val SOFTEST = 0.2f

        private fun windows(ms: Int) = ms * (SAMPLE_RATE / 1000) / SpeechDetector.WINDOW

        val BEGIN = windows(100)
        val BEFORE = windows(500)
        val PAUSE = windows(800)
        val AFTER = windows(400)
        val MAX = windows(20_000)
        val LOOK_BACK = windows(5_000)
    }
}
