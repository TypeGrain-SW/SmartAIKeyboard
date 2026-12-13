package com.github.dm17ryk.smartaikeyboard.ime

import java.text.BreakIterator

/**
 * The words and sentences next to the cursor that Delete takes (#38, #406, #407): how many characters
 * (UTF-16 units) one of them is, before the cursor or after it. Pure, so it can be tested.
 *
 * Everything works on the logical text, the order it is stored and typed in: "before the cursor" is
 * the same for right-to-left scripts (Hebrew, Arabic), whatever side the screen shows it on.
 * - A word: the spaces next to the cursor, then the word; a run of punctuation counts as a word of its
 *   own. Scripts written without spaces (Chinese, Japanese, Thai, ...) are split by [BreakIterator],
 *   one character at the least, never the whole run, and never with the word of another script next to it.
 * - A sentence ends at `.` `!` `?` `…` `؟` `۔` (and a few more) followed by a space, at `。` `！` `？`
 *   even with no space after them, and at a line break. Abbreviations with a dot inside (`e.g.`,
 *   `т.е.`, `U.S.`) do not end one; others (`Mr.`) do: exact abbreviation handling is not needed to
 *   delete fast, only that nothing breaks on them.
 */
object TextUnits {
    /** How many characters to delete for one word before the cursor in [before]: trailing spaces, then the word. */
    fun wordBack(before: String): Int {
        var i = before.length
        while (i > 0 && before[i - 1].isWhitespace()) i--
        if (i == 0) return before.length
        if (unspaced(before.codePointBefore(i))) return before.length - unspacedWordStart(before, i)
        val wordy = isWordChar(before[i - 1])
        while (i > 0 && !before[i - 1].isWhitespace() && isWordChar(before[i - 1]) == wordy && !unspaced(before.codePointBefore(i))) i--
        return before.length - i
    }

    /** How many characters [words] steps of [wordBack] delete from the end of [before]. */
    fun wordsBack(before: String, words: Int): Int = repeated(before, words, ::wordBack)

    /** How many characters to delete for one word after the cursor in [after]: leading spaces, then the word. */
    fun wordForward(after: String): Int {
        var i = 0
        while (i < after.length && after[i].isWhitespace()) i++
        if (i == after.length) return after.length
        if (unspaced(after.codePointAt(i))) return unspacedWordEnd(after, i)
        val wordy = isWordChar(after[i])
        while (i < after.length && !after[i].isWhitespace() && isWordChar(after[i]) == wordy && !unspaced(after.codePointAt(i))) i++
        return i
    }

    /**
     * How many characters to delete for one sentence before the cursor in [before]: the spaces and end
     * marks right before the cursor, then back to where the sentence starts (after the previous one's
     * end and the spaces after it, or after a line break). The spaces before it stay, so the next
     * sentence can be typed right away.
     */
    fun sentenceBack(before: String): Int {
        var i = before.length
        while (i > 0 && before[i - 1].isWhitespace()) i--
        // The sentence's own end marks and closing quotes, when the cursor is right after them.
        while (i > 0 && (before[i - 1] in ENDS || before[i - 1] in CLOSERS)) i--
        while (i > 0 && !sentenceStartsAt(before, i)) i--
        return before.length - i
    }

    /** How many characters [sentences] steps of [sentenceBack] delete from the end of [before]. */
    fun sentencesBack(before: String, sentences: Int): Int = repeated(before, sentences, ::sentenceBack)

    /**
     * How many characters to delete for one sentence after the cursor in [after]: leading spaces, then
     * up to the sentence's end marks with the spaces after them. A line break stays: the next step takes
     * it with the next line.
     */
    fun sentenceForward(after: String): Int {
        var i = 0
        while (i < after.length && after[i].isWhitespace()) i++
        while (i < after.length) {
            val c = after[i]
            if (c in LINE_BREAKS) return i
            i++
            if (c !in ENDS) continue
            while (i < after.length && (after[i] in ENDS || after[i] in CLOSERS)) i++
            if (i == after.length) return i
            val spaced = after[i].isWhitespace()
            if (c in UNSPACED_ENDS || spaced && !abbreviation(after, lastEndBefore(after, i))) {
                while (i < after.length && after[i].isWhitespace() && after[i] !in LINE_BREAKS) i++
                return i
            }
        }
        return i
    }

    /** Whether a sentence starts at [i] of [text]: right after a line break, an unspaced end mark, or an end mark and spaces. */
    private fun sentenceStartsAt(text: String, i: Int): Boolean {
        val c = text[i - 1]
        if (c in LINE_BREAKS || c in UNSPACED_ENDS) return true
        if (!c.isWhitespace()) return false
        var j = i - 1
        while (j > 0 && text[j - 1].isWhitespace()) {
            if (text[j - 1] in LINE_BREAKS) return true
            j--
        }
        var k = j
        while (k > 0 && text[k - 1] in CLOSERS) k--
        return k > 0 && text[k - 1] in ENDS && !abbreviation(text, k)
    }

    /** Where the last end mark before [i] ends (past it), skipping the closing quotes after it. */
    private fun lastEndBefore(text: String, i: Int): Int {
        var k = i
        while (k > 0 && text[k - 1] in CLOSERS) k--
        return k
    }

    /**
     * Whether the end mark right before [k] of [text] is the dot of an abbreviation: the word it ends
     * has a dot followed by a letter inside it (`e.g.`, `т.е.`, `U.S.`). `Wait...` is not one.
     */
    private fun abbreviation(text: String, k: Int): Boolean {
        if (k <= 0 || text[k - 1] != '.') return false
        var s = k - 1
        while (s > 0 && !text[s - 1].isWhitespace()) s--
        for (p in s until k - 2) if (text[p] == '.' && text[p + 1].isLetter()) return true
        return false
    }

    /** [step] taken [count] times from the end of [before]; how many characters they delete in all. */
    private inline fun repeated(before: String, count: Int, step: (String) -> Int): Int {
        var deleted = 0
        repeat(count) {
            if (deleted == before.length) return deleted
            deleted += step(before.substring(0, before.length - deleted))
        }
        return deleted
    }

    /**
     * Where the word of an unspaced script that ends at [end] of [text] starts: never before its run of
     * that script. Where [BreakIterator] has no dictionary for it, it gives the whole run as one word:
     * a run longer than [MAX_UNSPACED_WORD] then goes one character at a time.
     */
    private fun unspacedWordStart(text: String, end: Int): Int {
        var runStart = end
        while (runStart > 0 && unspaced(text.codePointBefore(runStart))) runStart -= Character.charCount(text.codePointBefore(runStart))
        val words = BreakIterator.getWordInstance()
        words.setText(text.substring(0, end))
        val start = words.preceding(end)
        val oneBack = end - Character.charCount(text.codePointBefore(end))
        if (start == BreakIterator.DONE || start >= end) return oneBack
        if (start <= runStart && text.codePointCount(runStart, end) > MAX_UNSPACED_WORD) return oneBack
        return maxOf(start, runStart).coerceAtMost(oneBack)
    }

    /** Where the word of an unspaced script that starts at [start] of [text] ends: never past its run; see [unspacedWordStart]. */
    private fun unspacedWordEnd(text: String, start: Int): Int {
        var runEnd = start
        while (runEnd < text.length && unspaced(text.codePointAt(runEnd))) runEnd += Character.charCount(text.codePointAt(runEnd))
        val words = BreakIterator.getWordInstance()
        words.setText(text)
        val end = words.following(start)
        val oneOn = start + Character.charCount(text.codePointAt(start))
        if (end == BreakIterator.DONE || end <= start) return oneOn
        if (end >= runEnd && text.codePointCount(start, runEnd) > MAX_UNSPACED_WORD) return oneOn
        return minOf(end, runEnd).coerceAtLeast(oneOn)
    }

    /** Whether [codePoint] is of a script written without spaces between words. */
    private fun unspaced(codePoint: Int): Boolean = try {
        Character.UnicodeScript.of(codePoint) in UNSPACED_SCRIPTS
    } catch (_: IllegalArgumentException) {
        false
    }

    private fun isWordChar(c: Char) = c.isLetterOrDigit() || c in WORD_MARKS

    /** Characters that belong to a word: apostrophes, hyphens and Hebrew geresh/gershayim. */
    private val WORD_MARKS = setOf('\'', '\u2019', '-', '\u05F3', '\u05F4')

    /** The longest word of an unspaced script taken at once when [BreakIterator] does not split its run, in characters. */
    private const val MAX_UNSPACED_WORD = 6

    private val UNSPACED_SCRIPTS = setOf(
        Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.THAI, Character.UnicodeScript.LAO, Character.UnicodeScript.KHMER,
        Character.UnicodeScript.MYANMAR,
    )

    /** End marks that end a sentence with no space after them (Chinese and Japanese). */
    private val UNSPACED_ENDS = setOf('\u3002', '\uFF01', '\uFF1F', '\uFF61')

    /**
     * Sentence end marks: . ! ? … ‼ ⁇ ⁈ ⁉, Arabic ؟, Urdu ۔, Devanagari । ॥, Armenian ։, Ethiopic ።,
     * Myanmar ။, and the unspaced ones.
     */
    private val ENDS = setOf(
        '.', '!', '?', '\u2026', '\u203C', '\u2047', '\u2048', '\u2049', '\u061F', '\u06D4',
        '\u0964', '\u0965', '\u0589', '\u1362', '\u104B',
    ) + UNSPACED_ENDS

    /** Closing quotes and brackets that may follow an end mark: `He said "Hi."` ends at the quote. */
    private val CLOSERS = setOf(
        '"', '\'', '\u201D', '\u2019', '\u00BB', '\u00AB', '\u203A', ')', ']', '}',
        '\u300D', '\u300F', '\uFF09', '\u3011',
    )

    private val LINE_BREAKS = setOf('\n', '\r', '\u2028', '\u2029', '\u0085')
}
