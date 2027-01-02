package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.debug.AddressToken

/**
 * The one rule for letters that are no word of their own but a piece of a user name, an address, a site or a
 * model number (#1229): nothing is learned from them, neither a word, a pair, a phrase, a fix, a name's capital nor a count.
 * That holds for what is judged by the finished text. An undo and a pick learn at once and see only what stands there
 * then: when the rest of the name is typed later, only the word they added is taken back ([FinalEditLearner]).
 *
 * A token is a run of text up to white space or a mark that ends a word or wraps it ([BREAKS]). It is such a name when it
 * holds a digit ("ab12cde", "7shop"), an at sign ("anna@zorbex"), an underscore ("zor_bex") or a dot between two
 * letters or digits ("zorbex.qrnt"). A period at the end of a word, or several dots in a row, is none of these.
 */
internal object CodeToken {
    /** Marks that end a token besides white space. Not a colon, a slash or a hyphen: links and names hold them. */
    private const val BREAKS = ",;!?،؛؟۔()[]{}<>\"«»“”„…–—"

    /** Whether the letters at [range] of [text] are part of such a token; of several words, whether any of them is. */
    fun holds(text: CharSequence, range: IntRange): Boolean = around(text, range).any { marks(text, it) }

    /** Where the whole token around the letters at [range] of [text] stands. */
    fun around(text: CharSequence, range: IntRange): IntRange {
        var start = range.first
        while (start > 0 && !breaks(text[start - 1])) start--
        var end = range.last + 1
        while (end < text.length && !breaks(text[end])) end++
        return start until end
    }

    fun breaks(c: Char): Boolean = c.isWhitespace() || c in BREAKS

    private fun marks(text: CharSequence, i: Int): Boolean = when (val c = text[i]) {
        '_' -> true
        '.' -> i > 0 && i < text.length - 1 && inName(text[i - 1]) && inName(text[i + 1])
        else -> c.isDigit() || AddressToken.isAt(c)
    }

    private fun inName(c: Char): Boolean = c.isDigit() || AutocorrectSession.isWordChar(c)
}