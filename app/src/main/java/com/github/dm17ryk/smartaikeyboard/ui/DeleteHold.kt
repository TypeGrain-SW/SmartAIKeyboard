package com.github.dm17ryk.smartaikeyboard.ui

/** What one step of Delete takes: a letter, a word or a sentence (#406, #407). */
enum class DeleteUnit { LETTER, WORD, SENTENCE }

/**
 * One hold of Delete without a slide (#407): what each repeat deletes and how long until the next. Pure,
 * so it can be tested without a View; [next] is given the time.
 *
 * Letters first, as before, every [LETTER_REPEAT_MS] after [INITIAL_DELAY_MS]. With [faster] on, after
 * [WORDS_AFTER_LETTERS] letters or [WORDS_AFTER_MS] of holding, whichever comes first, each repeat
 * deletes a word; after [SENTENCES_AFTER_MS] more, a sentence. Word and sentence repeats come slower,
 * so the finger can let go in time. With [faster] off every repeat is a letter, as before #407.
 *
 * [downAt]: when the key went down, in the clock [next] is given (SystemClock.uptimeMillis).
 */
internal class DeleteHold(private val faster: Boolean, private val downAt: Long) {
    /** One repeat: what it deletes, how long until the next, and whether it is the first of a new [unit]. */
    data class Step(val unit: DeleteUnit, val delayMs: Long, val newStage: Boolean)

    var unit: DeleteUnit = DeleteUnit.LETTER
        private set

    private var letters = 0
    private var stageAt = downAt

    /** The repeat due at [now]. */
    fun next(now: Long): Step {
        val before = unit
        if (faster) when (unit) {
            DeleteUnit.LETTER -> if (letters >= WORDS_AFTER_LETTERS || now - downAt >= WORDS_AFTER_MS) moveTo(DeleteUnit.WORD, now)
            DeleteUnit.WORD -> if (now - stageAt >= SENTENCES_AFTER_MS) moveTo(DeleteUnit.SENTENCE, now)
            DeleteUnit.SENTENCE -> Unit
        }
        if (unit == DeleteUnit.LETTER) letters++
        return Step(unit, delayAfter(unit), newStage = unit != before)
    }

    private fun moveTo(next: DeleteUnit, now: Long) {
        unit = next
        stageAt = now
    }

    companion object {
        /** From the press to the first repeat. */
        const val INITIAL_DELAY_MS = 350L
        /** Between letter repeats. */
        const val LETTER_REPEAT_MS = 60L
        /** Letters deleted before the repeats take words... */
        const val WORDS_AFTER_LETTERS = 15
        /** ...or this long a hold, whichever comes first. */
        const val WORDS_AFTER_MS = 1500L
        /** How long the repeats take words before they take sentences. */
        const val SENTENCES_AFTER_MS = 2000L
        /** Between word repeats. */
        const val WORD_REPEAT_MS = 300L
        /** Between sentence repeats. */
        const val SENTENCE_REPEAT_MS = 400L

        fun delayAfter(unit: DeleteUnit): Long = when (unit) {
            DeleteUnit.LETTER -> LETTER_REPEAT_MS
            DeleteUnit.WORD -> WORD_REPEAT_MS
            DeleteUnit.SENTENCE -> SENTENCE_REPEAT_MS
        }
    }
}
