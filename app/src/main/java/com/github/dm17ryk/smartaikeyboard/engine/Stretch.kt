package com.github.dm17ryk.smartaikeyboard.engine

/**
 * Words drawn out on purpose by repeating their last letter, as chat does in every language:
 * "nooo", "yesss", "дааа", "Даняяя", "כןןן" (#346). The corrector took the extra letters for
 * typos and replaced the word with the nearest dictionary word, often a different one ("Даняяя"
 * became "Давняя"), and the undo then taught the drawn-out spelling as a new word.
 *
 * The rule, by how many times the last letter repeats at the end of the word:
 * - **Three times or more** ("дааа", "Даняяя"): drawn out, whatever the word. No word of these
 *   languages ends in three of the same letter, and a key registering three times is far rarer
 *   than drawing a word out. The word drawn out is the run cut to one letter, or to two where only
 *   that is a known word ("seee" -> "see"); the more common of the two when both are ("tooo" ->
 *   "to"); one letter when neither is: a name the dictionary lacks ("Даняяя" -> "Даня").
 * - **Twice** ("Баа", "noo"): drawn out only when the word is one or two letters and a known word
 *   without the extra letter ([MAX_DOUBLED_BASE]), and the doubled spelling is not a common word
 *   of its own ("too", "see", "all"). A key registered twice is the usual typo, and the corrector
 *   puts a longer word right ("ссылкаа" -> "ссылка"); a short word has too few letters to tell the
 *   typo from the word, and drawing out a short word ("Баа", "даа", "noo") is the common case.
 * - A run **inside** the word ("helllo") is a typo: drawing out happens at the end of the word,
 *   and the corrector's reading of it is usually the same word anyway.
 * - A known **abbreviation** ("ИИ", "ООО", "CSS") is never drawn out: the corrector checks its list
 *   first ([Corrector.stretchedBase]).
 *
 * A drawn-out word is kept as typed, and it is learned and counted as the word it draws out,
 * never as a new word.
 */
internal object Stretch {
    /** Times the last letter must repeat at the end for any word to count as drawn out. */
    const val MIN_RUN = 3

    /** Longest known word a doubled last letter draws out ("ба" of "Баа"). */
    const val MAX_DOUBLED_BASE = 2

    /** How many times the last letter of [word] repeats at its end; 0 when it does not end in a letter. */
    fun trailingRun(word: String): Int {
        val last = word.lastOrNull()?.takeIf(Char::isLetter) ?: return 0
        return word.length - word.trimEnd { it == last }.length
    }

    /**
     * The word [lower] (lower case) draws out, in lower case; null when it is not drawn out.
     * [isKnown]: a dictionary or user word; [rank]: a dictionary word's rank, smaller being more
     * common, null for a word the dictionary lacks; [isCommon]: one of the language's common words.
     */
    fun baseOf(
        lower: String,
        isKnown: (String) -> Boolean,
        rank: (String) -> Int?,
        isCommon: (String) -> Boolean,
    ): String? {
        val run = trailingRun(lower)
        if (run < 2) return null
        val letter = lower.last()
        val one = lower.dropLast(run) + letter
        if (run < MIN_RUN) {
            return one.takeIf { it.length <= MAX_DOUBLED_BASE && !isCommon(lower) && isKnown(it) }
        }
        val two = one + letter
        return listOf(one, two).filter(isKnown).minByOrNull { rank(it) ?: Int.MAX_VALUE } ?: one
    }
}
