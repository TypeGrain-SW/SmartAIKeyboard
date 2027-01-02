package com.github.dm17ryk.smartaikeyboard.voice.own

import kotlin.math.log10

/**
 * The sound that gave no text yet, the last [Pieces.MAX] windows of it, as long as no piece of speech gave one. The
 * detector is not sure of speech in thin, noisy sound that the model understands (#1276), so the model is asked about it
 * once, before the user is told that nothing was heard. After a text that is believed a new one of these begins.
 *
 * A word nobody said is worse than that, and the model writes one or two into most noise. So it is asked only when the
 * detector was in doubt and the sound was clearly louder than its quietest part, and believed from [WORDS] words on.
 */
internal class Unheard {
    private val windows = ArrayDeque<FloatArray>()
    private val chances = ArrayDeque<Float>()
    private var isOver = false

    val size get() = windows.size

    /** The last window may be speech, and nothing gave a text yet. */
    val isInDoubt get() = !isOver && chances.last() >= DOUBT

    fun add(window: FloatArray, chance: Float) {
        if (isOver) return
        windows += window
        chances += chance
        if (windows.size <= Pieces.MAX) return
        windows.removeFirst()
        chances.removeFirst()
    }

    /** Lets go of the sound, and keeps no more. */
    fun drop() {
        isOver = true
        windows.clear()
        chances.clear()
    }

    /** The sound, if it may be speech; the first time only. */
    fun take(): FloatArray? {
        val sound = if (chances.any { it >= DOUBT } && isUneven()) FloatArray(windows.size * SpeechDetector.WINDOW) else null
        if (sound != null) windows.forEachIndexed { i, window -> window.copyInto(sound, i * SpeechDetector.WINDOW) }
        drop()
        return sound
    }

    private fun isUneven(): Boolean {
        val loud = windows.map { window -> 10 * log10(window.sumOf { (it * it).toDouble() } / window.size + SILENT) }.sorted()
        return loud[loud.size * 9 / 10] - loud[loud.size / 10] >= LOUDER_DB
    }

    companion object {
        /** Most speech that the detector missed had more; a street, into which the model wrote whole sentences, 0.16 and 0.22. */
        private const val DOUBT = 0.3f
        private const val LOUDER_DB = 10.0

        /** The power of sound that is as good as none: -80 dB. */
        private const val SILENT = 1e-8

        private const val WORDS = 3
        private val BETWEEN = Regex("\\s+")

        /** "Mm-hmm" and "I'm" are one word each. */
        fun isBelieved(text: String) = text.split(BETWEEN).count { part -> part.any { it.isLetterOrDigit() } } >= WORDS
    }
}