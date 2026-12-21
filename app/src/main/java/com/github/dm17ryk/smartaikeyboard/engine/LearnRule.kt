package com.github.dm17ryk.smartaikeyboard.engine

/**
 * When the keyboard may add a word to the user's words on its own (#89). One edit, one undo or one
 * pick is not enough: a typo the user went on to fix, a half-edited word or key mashing would join
 * the dictionary. A word joins only when it [looksLikeWord] and is confirmed: kept in an earlier
 * message too ([PersonalModel.wordCount], counted when a message is finished). An unknown word kept
 * as typed still waits for its own count (FinalEditLearner.AUTO_LEARN_COUNT). A dictionary word the
 * user put back over a correction is not a new word: it is kept as typed at once. A word the user
 * adds on the dictionary page joins at once, and words learned before stay.
 *
 * The same rule for every language: it looks only at letters, marks and Unicode scripts.
 */
object LearnRule {
    /** Uses in earlier messages that confirm a word: one, so a word is seen in two messages. */
    const val CONFIRMING_USES = 1.0
    const val MIN_LETTERS = 2
    /** Long enough for the compounds of languages that glue words together. */
    const val MAX_LETTERS = 32
    /** The same letter this many times in a row is not a word ("helllo" is a typo, "nooo" is drawn out, #346). */
    private const val MAX_RUN = 2
    /** Join the parts of a word, between letters only: "кто-то", "don't". */
    private const val JOINERS = "-'’"
    /** Marks written inside a word in any known language (Hebrew geresh and gershayim: "צ׳", "צה״ל"), after a letter. */
    private val WORD_MARKS: String = KnownLanguages.wordMarks

    /** [word], used [usesBefore] times in earlier messages, may be learned now. */
    fun confirmed(word: String, usesBefore: Double): Boolean = usesBefore >= CONFIRMING_USES && looksLikeWord(word)

    /**
     * [word] is shaped like a word: letters of one script, with marks (stress marks, niqqud, geresh)
     * and a hyphen or an apostrophe between letters; [MIN_LETTERS] to [MAX_LETTERS] letters, and no
     * letter more than [MAX_RUN] times in a row. No digits, punctuation, symbols or spaces.
     */
    fun looksLikeWord(word: String): Boolean {
        var letters = 0
        var script: Character.UnicodeScript? = null
        var previous = 0 // the code point before, 0 at the start
        var lastLetter = -1
        var run = 0
        var i = 0
        while (i < word.length) {
            val cp = word.codePointAt(i)
            i += Character.charCount(cp)
            when {
                Character.isLetter(cp) -> {
                    letters++
                    val s = scriptOf(cp)
                    if (script == null) script = s else if (s != script) return false
                    val lower = Character.toLowerCase(cp)
                    run = if (lower == lastLetter && Character.isLetter(previous)) run + 1 else 1
                    if (run > MAX_RUN) return false
                    lastLetter = lower
                }
                isMark(cp) -> if (previous == 0 || isJoiner(previous)) return false
                isJoiner(cp) -> if (!Character.isLetter(previous) && !isMark(previous)) return false
                else -> return false
            }
            previous = cp
        }
        if (isJoiner(previous)) return false
        return letters in MIN_LETTERS..MAX_LETTERS
    }

    private fun isJoiner(cp: Int): Boolean = cp < Char.MIN_SURROGATE.code && cp.toChar() in JOINERS

    private fun isMark(cp: Int): Boolean =
        (cp < Char.MIN_SURROGATE.code && cp.toChar() in WORD_MARKS) || when (Character.getType(cp).toByte()) {
            Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
            else -> false
        }

    /** The script of a letter; Japanese writes one word in kanji and kana, so those count as one. */
    private fun scriptOf(cp: Int): Character.UnicodeScript = when (val s = Character.UnicodeScript.of(cp)) {
        Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> Character.UnicodeScript.HAN
        else -> s
    }
}
