package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.WordMarks
import java.text.BreakIterator

/**
 * The words and sentences next to the cursor that Delete takes (#38, #406, #407): how many characters
 * (UTF-16 units) one of them is, before the cursor or after it. Pure, so it can be tested.
 *
 * Everything works on the logical text, the order it is stored and typed in: "before the cursor" is
 * the same for right-to-left scripts (Hebrew, Arabic), whatever side the screen shows it on.
 * - Nothing splits a character from its combining marks (accents, vowel signs, niqqud) or an emoji from
 *   the ones it is joined to with a zero-width joiner.
 * - A word: the spaces next to the cursor, then the word; a run of punctuation counts as a word of its
 *   own. Scripts written without spaces (Chinese, Japanese, Thai, ...) are split by [BreakIterator],
 *   one character at the least, never the whole run, and never with the word of another script next to it.
 * - A sentence ends at `.` `!` `?` `…` `؟` `۔` (and a few more) followed by a space, at `。` `！` `？`
 *   even with no space after them (with the closing quotes after them: `「一。」二。`), and at a line break. Abbreviations with a dot inside (`e.g.`,
 *   `т.е.`, `U.S.`) do not end one; others (`Mr.`) do: exact abbreviation handling is not needed to
 *   delete fast, only that nothing breaks on them.
 */
object TextUnits {
    /** How many characters to delete for one word before the cursor in [before]: trailing spaces, then the word. */
    fun wordBack(before: String): Int {
        var i = before.length
        while (i > 0 && before[i - 1].isWhitespace()) i--
        if (i == 0) return before.length
        val last = clusterStart(before, i)
        if (unspaced(before.codePointAt(last))) return before.length - unspacedWordStart(before, i)
        val wordy = isWordChar(before.codePointAt(last))
        i = last
        while (i > 0) {
            val start = clusterStart(before, i)
            if (!inWordRun(before.codePointAt(start), wordy)) break
            i = start
        }
        return before.length - i
    }

    /**
     * [count] characters before the cursor, as [TextUnits] found them in [before], made safe to delete:
     * when they reach back to the start of a read that stopped short of the field's start ([whole]
     * false), the character there may have been cut in two (a lone low surrogate, marks without their
     * letter), so it stays.
     */
    fun safeBack(before: String, count: Int, whole: Boolean): Int {
        if (whole || count < before.length || before.isEmpty()) return count
        // A flag is a pair of regional indicators, paired from the cursor's side: the cut may leave half of one.
        val s = if (Character.isLowSurrogate(before[0])) 1 else 0
        if (s < before.length && isRegional(before.codePointAt(s))) {
            var e = s
            while (e < before.length && isRegional(before.codePointAt(e))) e += 2
            val odd = (e - s) / 2 % 2 == 1
            return before.length - when {
                odd -> s + 2
                s == 1 -> 1
                else -> s + 4
            }
        }
        return before.length - clusterEnd(before, 0)
    }

    /** [count] characters after the cursor made safe to delete, as [safeBack]: the last character a short read ends on stays. */
    fun safeForward(after: String, count: Int, whole: Boolean): Int {
        if (whole || count < after.length || after.isEmpty()) return count
        val s = if (Character.isHighSurrogate(after[after.length - 1])) after.length - 1 else after.length
        if (s > 0 && isRegional(after.codePointBefore(s))) {
            var r = s
            while (r > 0 && isRegional(after.codePointBefore(r))) r -= 2
            val odd = (s - r) / 2 % 2 == 1
            return when {
                odd -> s - 2
                s < after.length -> s
                else -> s - 4
            }
        }
        return clusterStart(after, after.length)
    }

    /** How many characters [words] steps of [wordBack] delete from the end of [before]. */
    fun wordsBack(before: String, words: Int): Int = repeated(before, words, ::wordBack)

    /** How many characters to delete for one word after the cursor in [after]: leading spaces, then the word. */
    fun wordForward(after: String): Int {
        var i = 0
        while (i < after.length && after[i].isWhitespace()) i++
        if (i == after.length) return after.length
        if (unspaced(after.codePointAt(i))) return unspacedWordEnd(after, i)
        val wordy = isWordChar(after.codePointAt(i))
        while (i < after.length && inWordRun(after.codePointAt(i), wordy)) i = clusterEnd(after, i)
        return i
    }

    /** Whether a character whose base is [base] goes on a run of word characters ([wordy]) or of punctuation. */
    private fun inWordRun(base: Int, wordy: Boolean) =
        !Character.isWhitespace(base) && !Character.isSpaceChar(base) && isWordChar(base) == wordy && !unspaced(base)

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
        while (i > 0 && baseBefore(before, i).let { it in ENDS || isCloser(it) }) i = clusterStart(before, i)
        while (i > 0 && !sentenceStartsAt(before, i)) i = clusterStart(before, i)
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
            i = clusterEnd(after, i)
            if (c !in ENDS) continue
            while (i < after.length && (after[i] in ENDS || isCloser(after[i]))) i = clusterEnd(after, i)
            if (i == after.length) return i
            val spaced = after[i].isWhitespace()
            if (c in UNSPACED_ENDS || spaced && !abbreviation(after, lastEndBefore(after, i))) {
                while (i < after.length && after[i].isWhitespace() && after[i] !in LINE_BREAKS) i++
                return i
            }
        }
        return i
    }

    /**
     * Whether a sentence starts at [i] of [text]: right after a line break, an unspaced end mark (with
     * the closing quotes after it, space or not), or an end mark, its closing quotes and spaces.
     */
    private fun sentenceStartsAt(text: String, i: Int): Boolean {
        val c = baseBefore(text, i)
        if (c in LINE_BREAKS || c in UNSPACED_ENDS) return true
        if (isCloser(c)) {
            val k = lastEndBefore(text, i)
            return k > 0 && baseBefore(text, k) in UNSPACED_ENDS
        }
        if (!c.isWhitespace()) return false
        var j = clusterStart(text, i)
        while (j > 0 && text[j - 1].isWhitespace()) {
            if (text[j - 1] in LINE_BREAKS) return true
            j--
        }
        val k = lastEndBefore(text, j)
        return k > 0 && baseBefore(text, k) in ENDS && !abbreviation(text, k)
    }

    /** Where the last end mark before [i] ends (past it), skipping the closing quotes after it. */
    private fun lastEndBefore(text: String, i: Int): Int {
        var k = i
        while (k > 0 && isCloser(baseBefore(text, k))) k = clusterStart(text, k)
        return k
    }

    /**
     * Whether the end mark right before [k] of [text] is the dot of an abbreviation: the word it ends
     * has a dot followed by a letter inside it (`e.g.`, `т.е.`, `U.S.`). `Wait...` is not one.
     */
    private fun abbreviation(text: String, k: Int): Boolean {
        if (k <= 0) return false
        val dot = clusterStart(text, k)
        if (text[dot] != '.') return false
        var s = dot
        while (s > 0 && !text[s - 1].isWhitespace()) s--
        for (p in s until dot - 1) if (text[p] == '.' && text[p + 1].isLetter()) return true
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
        while (runStart > 0) {
            val s = clusterStart(text, runStart)
            if (!unspaced(text.codePointAt(s))) break
            runStart = s
        }
        val words = BreakIterator.getWordInstance()
        words.setText(text.substring(0, end))
        val start = words.preceding(end)
        val oneBack = clusterStart(text, end)
        if (start == BreakIterator.DONE || start >= end) return oneBack
        if (start <= runStart && text.codePointCount(runStart, end) > MAX_UNSPACED_WORD) return oneBack
        return maxOf(start, runStart).coerceAtMost(oneBack)
    }

    /** Where the word of an unspaced script that starts at [start] of [text] ends: never past its run; see [unspacedWordStart]. */
    private fun unspacedWordEnd(text: String, start: Int): Int {
        var runEnd = start
        while (runEnd < text.length && unspaced(text.codePointAt(runEnd))) runEnd = clusterEnd(text, runEnd)
        val words = BreakIterator.getWordInstance()
        words.setText(text)
        val end = words.following(start)
        val oneOn = clusterEnd(text, start)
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

    /**
     * Where the character that ends at [end] of [text] starts, as the eye sees one (a grapheme cluster):
     * its base with the marks on it, and what a zero-width joiner joins to it (the people of a family emoji).
     */
    private fun clusterStart(text: String, end: Int): Int {
        val last = text.codePointBefore(end)
        var i = end - Character.charCount(last)
        // The two regional indicators of a flag, paired from [end], which is where a character ends.
        if (isRegional(last) && i > 0 && isRegional(text.codePointBefore(i))) i -= 2
        while (i > 0) {
            val prev = text.codePointBefore(i)
            if (!attaches(text.codePointAt(i)) && prev != ZWJ) break
            i -= Character.charCount(prev)
        }
        return i
    }

    /** Where the character that starts at [start] of [text] ends; see [clusterStart]. */
    private fun clusterEnd(text: String, start: Int): Int {
        var i = start
        do {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (cp == ZWJ && i < text.length) i += Character.charCount(text.codePointAt(i))
            if (isRegional(cp) && i == start + 2 && i < text.length && isRegional(text.codePointAt(i))) i += 2
        } while (i < text.length && attaches(text.codePointAt(i)))
        return i
    }

    /** The base of the character that ends at [i] of [text]: the double exclamation of its emoji form, whatever marks or selectors follow it. */
    private fun baseBefore(text: String, i: Int): Char = text[clusterStart(text, i)]

    /** Whether [cp] belongs to the character before it: a combining mark, a joiner, a skin tone or an emoji tag. */
    private fun attaches(cp: Int): Boolean = when (Character.getType(cp)) {
        Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt() -> true
        else -> cp == ZWJ || cp == ZWNJ || cp in SKIN_TONES || cp in EMOJI_TAGS
    }

    private fun isWordChar(cp: Int) = Character.isLetterOrDigit(cp) || cp < 0x10000 && cp.toChar().let { it in WORD_JOINERS || it in WordMarks }

    /** Closing quotes and brackets: the ones listed, and any Unicode closing (Pe) or final quote (Pf) mark. */
    private fun isCloser(c: Char): Boolean {
        if (c in CLOSERS) return true
        val type = Character.getType(c)
        return type == Character.END_PUNCTUATION.toInt() || type == Character.FINAL_QUOTE_PUNCTUATION.toInt()
    }

    private const val ZWJ = 0x200D

    /** Whether [cp] is a regional indicator: two of them make a country's flag. */
    private fun isRegional(cp: Int) = cp in 0x1F1E6..0x1F1FF
    private const val ZWNJ = 0x200C
    private val SKIN_TONES = 0x1F3FB..0x1F3FF
    private val EMOJI_TAGS = 0xE0020..0xE007F

    /** Characters that belong to a word beside the marks inside words ([WordMarks]): apostrophes and hyphens. */
    private const val WORD_JOINERS = "'\u2019-"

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
