package com.github.dm17ryk.smartaikeyboard.engine.nlm

import java.text.Normalizer
import java.util.Locale

/**
 * Text as the neural model was trained on it (#489): lower-case words of letters, one sentence at a
 * time. Hebrew points and cantillation marks are dropped, digits and punctuation split words.
 */
object NeuralText {
    private val LETTERS = Regex("\\p{L}+")
    private val HEBREW_MARKS = Regex("[֑-ׇ]")

    /** Characters that end a sentence: the model starts again after them. */
    private const val SENTENCE_ENDS = ".!?…\n؟。"

    /** The words of [text], normalized. */
    fun words(text: CharSequence): List<String> {
        if (text.isEmpty()) return emptyList()
        var s = Normalizer.normalize(text, Normalizer.Form.NFD)
        s = HEBREW_MARKS.replace(s, "")
        s = Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        return LETTERS.findAll(s).map { it.value }.toList()
    }

    /** The normalized form of one word; null when [text] holds no word or several ("don't"). */
    fun word(text: CharSequence): String? = words(text).singleOrNull()

    /** The text of the sentence [before] ends in: everything after its last sentence end. */
    fun currentSentence(before: CharSequence): CharSequence {
        for (i in before.length - 1 downTo 0) {
            if (before[i] in SENTENCE_ENDS) return before.subSequence(i + 1, before.length)
        }
        return before
    }

    /** Whether [before] ends a sentence, spaces aside: the next word starts a new one. */
    fun endsSentence(before: CharSequence): Boolean {
        for (i in before.length - 1 downTo 0) {
            val c = before[i]
            if (c == '\n') return true
            if (c.isWhitespace()) continue
            return c in SENTENCE_ENDS
        }
        return true
    }
}
