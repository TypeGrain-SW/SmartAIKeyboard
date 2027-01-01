package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.debug.AddressToken
import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.Emoticons
import com.github.dm17ryk.smartaikeyboard.engine.ScriptNormalizer
import java.lang.Character.UnicodeScript

/**
 * The word the cursor was put in or next to, with nothing typed and nothing selected (#385): its
 * candidates go on the strip, and the one tapped takes the place of the whole word.
 *
 * Words are told apart as typing tells them, in the text's own (logical) order, so a right-to-left
 * field works the same way:
 * - letters and the marks inside words, with a hyphen ("кто-то") or an apostrophe ("don't") between
 *   two of them; the cursor may be at the word's start, in its middle or at its end;
 * - the corrector checks the word as Space would: in one alphabet ([ScriptNormalizer], #245), and of
 *   a word with an apostrophe only the part before it when the rest is a contraction ending ("dno't"
 *   is checked as "dno", "'t" kept), as [AutocorrectSession] does while typing. A longer rest
 *   ("o'clock") is a word of its own, left alone, like a word with a stress mark or a geresh;
 * - no word glued to a digit, a link, an address or a name in code ("site.com", "a@b", "x_y", ":rose"),
 *   none that ends an emoticon ("xD"), none in another alphabet than the keys', and none that may be
 *   cut off by the end of what the editor gave.
 *
 * Pure Kotlin: the keyboard reads the text around the cursor and passes it to [find].
 */
data class CursorWord(
    /** The whole word, as it is in the field. */
    val word: String,
    /** How many of its characters are before the cursor: 0 at its start, its length at its end. */
    val before: Int,
    /** The word before it, as typing passes it to the corrector ([AutocorrectSession.previousWordOf]). */
    val context: String?,
    /** What the corrector checks: the word, or its part before an apostrophe, in one alphabet. */
    val checked: String,
    /** What follows [checked] in the word and stays as it is: a contraction's apostrophe and ending, or nothing. */
    val ending: String,
    /** The text read before the word, so a pick finds the word's place in the learner's journal. */
    val textBefore: String = "",
    /** [textBefore] is all of it, from the start of the field. */
    val fieldStart: Boolean = false,
    /** A period follows the word ("кв. 7"): a short form is not offered, its period is there (#795). */
    val periodAfter: Boolean = false,
    /** It is a piece of a user name or a model number ("covid" of "covid-19"): a pick for it teaches nothing ([CodeToken], #1229). */
    val inToken: Boolean = false,
) {
    /** How many of its characters are after the cursor. */
    val after: Int get() = word.length - before

    /** Where the cursor is in the word, for the debug log: start, middle or end. */
    val at: String get() = when (before) {
        0 -> "start"
        word.length -> "end"
        else -> "middle"
    }

    /**
     * What the strip shows for the word, as it shows a typed word: the correction Space would make in
     * the middle, highlighted, with the word itself on the left to keep it; with no correction, the word
     * itself in the middle between the corrector's next best words. Null when there is nothing better
     * than the word: no correction and no other candidate. [autoCorrect]: the user's autocorrect is on.
     */
    fun offer(result: Corrector.Result, autoCorrect: Boolean): Offer? {
        fun whole(text: String) = text + ending
        // A word that has its own apostrophe ("she'll" for "shell") takes no second one: "shell's" is no "she'll's" (#921).
        fun fits(text: String) = ending.isEmpty() || text.none { it in APOSTROPHES }
        val correction = result.autoCorrection?.takeIf { autoCorrect && fits(it) }?.let(::whole)?.takeIf { it != word }
        // The word in one alphabet, when it was typed in two: what Space would put in.
        val kept = whole(result.typed)
        // A short form ("кв.") where the word already has its period would write a second one (#795).
        val others = result.suggestions.filter { fits(it.text) }.map { whole(it.text) }
            .filter { it != word && it != correction && it != kept && !(periodAfter && it.endsWith('.')) }.distinct()
        return when {
            correction != null -> Offer(word, correction, others.firstOrNull(), corrected = true, extra = others.drop(1))
            kept != word -> Offer(others.getOrNull(0), kept, others.getOrNull(1), corrected = false, extra = others.drop(2))
            others.isEmpty() -> null
            else -> Offer(others[0], word, others.getOrNull(1), corrected = false, extra = others.drop(2))
        }
    }

    /**
     * What a pick of [picked] teaches, in the form the corrector looks it up: [checked] to the picked
     * word less the same [ending] ("cna't" -> "can't" teaches "cna" -> "can"), as typing learns the
     * part before an apostrophe. Null when [picked] does not end with [ending]: then nothing is learned,
     * since no part of it lines up with what is checked.
     */
    fun learnedPick(picked: String): Pair<String, String>? {
        if (!picked.endsWith(ending)) return null
        val head = picked.dropLast(ending.length)
        return if (head.isEmpty()) null else checked to head
    }

    /**
     * A pick of [picked] as typing journals a contraction: its part before the apostrophe, [checked],
     * to the picked word less the same [ending] (the whole picked word when it lacks that ending), so
     * the pick finds the entry typing left ([FinalEditLearner.onReplaced]). Null for a word without an
     * ending. [id]: the word's number in the pick's event.
     */
    fun headPick(picked: String, id: Int): CommittedWord? {
        if (ending.isEmpty()) return null
        val committed = learnedPick(picked)?.second ?: picked
        return CommittedWord(checked, committed, corrected = false, touches = null, picked = true, id = id, startOfSentence = context == BigramModel.START, inToken = inToken)
    }

    /**
     * The strip's three slots, left to right; null for an empty slot. A slot with the word itself keeps
     * it as it is. [corrected]: the middle is the correction Space would make.
     */
    data class Offer(val left: String?, val middle: String, val right: String?, val corrected: Boolean, val extra: List<String> = emptyList()) {
        val texts: List<String?> get() = listOf(left, middle, right)
    }

    companion object {
        /**
         * Characters read before the cursor: the longest word plus the corrector's context. Within
         * [CursorText.BEFORE_WINDOW], so a selection report's one read serves it (#345).
         */
        const val READ_BEFORE = 100
        /** Characters read after the cursor: the longest word and the character after it ([CursorText.AFTER_WINDOW]). */
        const val READ_AFTER = 50
        /** The longest word offered for; a longer run may be cut off. */
        const val MAX_LENGTH = 48
        /** The longest contraction ending after an apostrophe: "m", "s", "t", "d", "re", "ve", "ll". */
        private const val CONTRACTION_END_MAX = 2
        /** The typewriter apostrophe and the typographic one. */
        private const val APOSTROPHES = "'’"
        /** Joins two parts of one word when it stands between letters. */
        private const val JOINERS = "-$APOSTROPHES"
        /** Glued to a word, these make it part of a link, an address, a tag or a name in code. */
        private const val TOKEN_MARKS = "@/\\_#$%&=+~^|<>"
        /** A dot or a colon right between a word and a letter or digit ("site.com", "v1.2", "key:value"). */
        private const val INNER_DOTS = ".:"

        /**
         * The word around the cursor, or null when there is none to offer for. [before] and [after] are
         * the text before and after the cursor as the editor gave them; [beforeWhole] / [afterWhole]:
         * nothing more is there (the start / end of the field). [script]: the alphabet of the keys, null
         * when unknown. [letterMarks]: the marks its corrector takes in a word ([Corrector.letterMarks]).
         */
        fun find(
            before: CharSequence, beforeWhole: Boolean, after: CharSequence, afterWhole: Boolean, script: UnicodeScript?,
            letterMarks: String = "",
        ): CursorWord? {
            val text = before.toString() + after
            val cursor = before.length
            val range = rangeAt(text, cursor) ?: return null
            // A word of an address ("zorbex" of "anna@zorbex.qrnt") is never offered for, nor logged (#662).
            if (AddressToken.around(text, cursor, cursor)) return null
            val start = range.first
            val end = range.last + 1
            if ((start == 0 && !beforeWhole) || (end == text.length && !afterWhole)) return null // may be cut off
            val word = text.substring(start, end)
            if (word.length > MAX_LENGTH || word.none(Char::isLetter) || AutocorrectSession.hasUncheckedMark(word, letterMarks)) return null
            // A colon right before a word starts an emoji code (":rose", #42), an emoticon or a link ("https:").
            if (text.getOrNull(start - 1) == ':') return null
            if (glued(text.getOrNull(start - 1), text.getOrNull(start - 2)) || glued(text.getOrNull(end), text.getOrNull(end + 1))) return null
            if (script != null && word.none { it.isLetter() && UnicodeScript.of(it.code) == script }) return null
            // "xD", the "D" of ":D": an emoticon, never corrected (#288).
            if (Emoticons.emojiBefore(text.substring(0, end), fieldStart = beforeWhole) != null) return null
            val apostrophe = word.indexOfFirst { it in APOSTROPHES }
            val head = if (apostrophe < 0) word else word.substring(0, apostrophe)
            val ending = word.substring(head.length)
            // "o'clock": a word of its own; typing leaves both parts as typed, and so does this.
            if (ending.drop(1).length > CONTRACTION_END_MAX || ending.drop(1).any { it in APOSTROPHES }) return null
            val textBefore = text.substring(0, start)
            val context = AutocorrectSession.previousWordOf(textBefore, atFieldStart = beforeWhole)
            return CursorWord(word, cursor - start, context, ScriptNormalizer.normalize(head, script), ending, textBefore, beforeWhole,
                periodAfter = text.getOrNull(end) == '.', inToken = CodeToken.holds(text, start until end))
        }

        /** Editing uses the same boundaries, including marks, without the corrector's exclusions. */
        internal fun rangeAt(text: String, cursor: Int): IntRange? {
            var start = cursor
            while (start > 0 && inWord(text, start - 1)) start--
            var end = cursor
            while (end < text.length && inWord(text, end)) end++
            if (start == end) return null
            return start until end
        }

        /** The character at [i] of [text] belongs to a word: a letter or mark, or a joiner between two. */
        private fun inWord(text: String, i: Int): Boolean {
            if (letterOrMarkAt(text, i)) return true
            return text[i] in JOINERS && i > 0 && i < text.lastIndex &&
                letterOrMarkAt(text, i - 1) && letterOrMarkAt(text, i + 1)
        }

        /** The char at [i] is a letter or mark, or half of one outside the basic plane (Deseret, Adlam). */
        private fun letterOrMarkAt(text: String, i: Int): Boolean =
            if (text[i].isSurrogate()) wordCodePoint(text, i) else AutocorrectSession.isWordChar(text[i])

        /** Whether the surrogate at [i] is half of a whole pair that is a letter or a mark. */
        private fun wordCodePoint(text: String, i: Int): Boolean {
            val c = text[i]
            val start = when {
                c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate() -> i
                c.isLowSurrogate() && i > 0 && text[i - 1].isHighSurrogate() -> i - 1
                else -> return false
            }
            val cp = text.codePointAt(start)
            return Character.isLetter(cp) || when (Character.getType(cp).toByte()) {
                Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
                else -> false
            }
        }

        /** [outside], right next to a word, and [beyond], the character past it, make the word part of something else. */
        private fun glued(outside: Char?, beyond: Char?): Boolean = when {
            outside == null -> false
            outside.isDigit() || outside in TOKEN_MARKS -> true
            outside in INNER_DOTS -> beyond != null && beyond.isLetterOrDigit()
            else -> false
        }
    }
}
