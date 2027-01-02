package com.github.dm17ryk.smartaikeyboard.voice.own

import kotlin.math.log10

/**
 * The sound that gave no text yet, the last [Pieces.MAX] windows of it, as long as no piece of speech gave one. The
 * detector is not sure of speech in thin, noisy sound that the model understands (#1276), so the model is asked about it
 * after [PauseHearing.ASK] without speech or at the end, about each part of it once. After a text that is believed a new
 * one of these begins; after another answer this one goes on with what comes.
 *
 * A word nobody said is worse than that, and the model writes one or two into most noise. So it is asked only when the
 * detector was in doubt and the sound was clearly louder than its quietest part, and believed from [WORDS] words on.
 */
internal class Unheard(
    /** After a text that was believed: what follows is the same thin voice. */
    val isThinVoice: Boolean = false,
) {
    private val windows = ArrayDeque<FloatArray>()
    private val chances = ArrayDeque<Float>()
    private var isOver = false

    val size get() = windows.size

    /** Samples since the last sound that may be speech. */
    var still = 0L
        private set

    /** The last window is likely speech, so the listening does not end, and nothing gave a text yet. */
    val isLikely get() = !isOver && chances.last() >= LIKELY

    /** Something in it may be speech that has ended: the model can be asked. */
    val isDue get() = isDoubtful && still >= PauseHearing.ASK

    fun add(window: FloatArray, chance: Float) {
        if (isOver) return
        still = if (chance >= DOUBT) 0 else still + window.size
        windows += window
        chances += chance
        if (windows.size <= if (!isDoubtful) LEAD else if (isThinVoice) 2 * Pieces.MAX else Pieces.MAX) return
        windows.removeFirst()
        chances.removeFirst()
    }

    /** Something in it may be speech. */
    val isDoubtful get() = chances.any { it >= DOUBT }

    /** Lets go of the sound, and keeps no more. */
    fun drop() {
        isOver = true
        windows.clear()
        chances.clear()
    }

    /** The sound of [count] windows from [from] on, which stay. */
    fun sound(from: Int, count: Int) = FloatArray(count * SpeechDetector.WINDOW).also { sound ->
        for (i in 0 until count) windows[from + i].copyInto(sound, i * SpeechDetector.WINDOW)
    }

    /** Lets go of the first [count] windows. */
    fun forget(count: Int) = repeat(count) {
        windows.removeFirst()
        chances.removeFirst()
    }

    /** The sound, if it may be speech. It is let go of in any case, and what comes is kept. */
    fun take(): FloatArray? {
        if (windows.size > Pieces.MAX) forget(windows.size - Pieces.MAX)
        val sound = if (isDoubtful && isUneven()) sound(0, windows.size) else null
        windows.clear()
        chances.clear()
        return sound
    }

    private fun isUneven(): Boolean {
        val loud = windows.map { window -> 10 * log10(window.sumOf { (it * it).toDouble() } / window.size + SILENT) }.sorted()
        return loud[loud.size * 9 / 10] - loud[loud.size / 10] >= LOUDER_DB
    }

    companion object {
        /** Measured (#1293): with the model asked from here on, a third fewer wrong words in thin, noisy speech, and no word more in 622 recordings of noise. */
        private const val DOUBT = 0.1f

        /** A quiet room is above [DOUBT] now and then, and would keep the microphone on; above this it is not. */
        private const val LIKELY = 0.3f
        private const val LOUDER_DB = 10.0

        /** So much is kept before something may be speech, 5 s: more silence would hide that the speech is louder. */
        private val LEAD = Pieces.MAX / 4

        /** The power of sound that is as good as none: -80 dB. */
        private const val SILENT = 1e-8

        private const val WORDS = 3
        private val BETWEEN = Regex("\\s+")

        /** "Mm-hmm" and "I'm" are one word each. */
        fun isBelieved(text: String) = text.split(BETWEEN).count { part -> part.any { it.isLetterOrDigit() } } >= WORDS
    }
}