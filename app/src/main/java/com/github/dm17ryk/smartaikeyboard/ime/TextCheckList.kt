package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.TextChecker

/**
 * What the text check's list (#126) shows of a finding, and the edit Apply and Apply all make. Pure:
 * positions are absolute in the field, as [TextChecker.Finding] has them once placed.
 */
object TextCheckList {

    /** A finding as its row shows it: [before] (the words around it as they are) and [after] (as they would be). */
    data class Shown(val before: String, val after: String)

    /**
     * The words around [f] in its sentence, before and after: from the start of the word it touches to
     * the end of the word it touches. A finding that touches no word on either side takes the words
     * beyond the spaces ("Two  words" → "Two words", "Москва - столица" → "Москва — столица");
     * "Hello ," → "Hello," stops at the comma.
     */
    fun shown(f: TextChecker.Finding): Shown {
        val s = f.sentence
        val a = f.start - f.sentenceStart
        val b = f.end - f.sentenceStart
        var left = a
        while (left > 0 && !s[left - 1].isWhitespace()) left--
        var right = b
        while (right < s.length && !s[right].isWhitespace()) right++
        val alone = left == a && right == b
        if (alone) {
            while (left > 0 && s[left - 1] == ' ') left--
            while (left > 0 && !s[left - 1].isWhitespace()) left--
            while (right < s.length && s[right] == ' ') right++
            while (right < s.length && !s[right].isWhitespace()) right++
        }
        val before = s.substring(left, right)
        val after = s.substring(left, a) + f.replacement + s.substring(b, right)
        return Shown(before.trim(), after.trim())
    }

    /** "before → after", the arrow pointing the way the text runs (← in Hebrew). */
    fun arrow(shown: Shown): String =
        "${shown.before} ${arrowAfter(shown.before)} ${shown.after}"

    /** The arrow to what follows [text], pointing the way the text runs. */
    fun arrowAfter(text: String): String = if (rightToLeft(text)) "←" else "→"

    /** Whether [text]'s first letter of a strong direction is right to left (Hebrew, Arabic). */
    fun rightToLeft(text: String): Boolean {
        // Whole characters: half of an emoji counts as a left-to-right letter.
        for (c in text.codePoints()) {
            when (Character.getDirectionality(c)) {
                Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
                Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
            }
        }
        return false
    }

    /**
     * Whether [field] still holds the sentence of each of [found], where it was: what is applied
     * replaces only text the check saw.
     */
    fun holds(field: RewriteEdit.Field, found: List<TextChecker.Finding>): Boolean =
        found.all { RewriteEdit.holds(field, it.sentenceStart, it.sentence) && bounded(field, it) }

    /**
     * Whether the sentence of [f] is the same sentence in [field], not a part of a longer one: the text
     * after it starts a new word (or the read ends), and the text before it ends a word. The sentence
     * is saved without its trailing blank, so "We need the the" also fits inside "We need the theory".
     */
    private fun bounded(field: RewriteEdit.Field, f: TextChecker.Finding): Boolean {
        val text = field.text
        val from = f.sentenceStart - field.offset
        val to = from + f.sentence.length
        val before = text.getOrNull(from - 1)
        val after = text.getOrNull(to)
        val startOk = before == null || before.isWhitespace()
        val endOk = after == null || after.isWhitespace() || f.sentence.lastOrNull()?.isWhitespace() == true
        return startOk && endOk
    }

    /**
     * The one edit that applies [found] (one undo step, #367): [field]'s text from the first of them to
     * the end of the last, each replaced. Null for none. The caller checked that they [holds].
     */
    fun edit(field: RewriteEdit.Field, found: List<TextChecker.Finding>): RewriteEdit.Edit? {
        if (found.isEmpty()) return null
        val sorted = TextChecker.withoutOverlaps(found)
        val text = field.text
        val sb = StringBuilder()
        var at = sorted.first().start
        for (f in sorted) {
            sb.append(text, at - field.offset, f.start - field.offset)
            sb.append(f.replacement)
            at = f.end
        }
        return RewriteEdit.Edit(sorted.first().start, sorted.last().end, sb.toString())
    }

    /**
     * Where a cursor (or selection end) at [cursor] is after [edit] applies [found]: it moves by the length
     * change of every finding wholly before it, so it stays at the same place in the text between them.
     * One inside a finding's replaced text goes to the same distance into its replacement, at most its end.
     */
    fun cursorAfter(found: List<TextChecker.Finding>, cursor: Int): Int {
        var shift = 0
        for (f in TextChecker.withoutOverlaps(found)) {
            if (cursor >= f.end) {
                shift += f.replacement.length - (f.end - f.start)
            } else {
                if (cursor > f.start) return f.start + shift + minOf(cursor - f.start, f.replacement.length)
                break
            }
        }
        return cursor + shift
    }
}
