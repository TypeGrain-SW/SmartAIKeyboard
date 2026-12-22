package com.github.dm17ryk.smartaikeyboard.debug

/**
 * What counts as an e-mail address for the debug log (#662), in one place, free of Android types: the log's mask
 * ([LogMask]), the keyboard's flag on its events and the words it reads context from all use this rule.
 *
 * A token is a run of text with no white space in it. It is an address when it holds an `@` (`@`, `＠`, `﹫`) with a
 * character that is no `@` before it; what is after the `@` and which characters make the rest (`_`, `。` `．` `｡`, combining
 * marks, a zero-width non-joiner, quotes) does not matter. A token whose right side is still empty counts (the domain is being
 * typed). A token that starts with the `@` (a mention such as `@name`, or a domain typed before its local part) is none, and
 * a lone `@` neither: they stay readable.
 */
object AddressToken {
    /** How far from the cursor the token around it is read: a longer token is taken for an address, in doubt. */
    const val MAX_SCAN = 300

    /** White space, also the no-break and other space characters. */
    fun isSpace(c: Char): Boolean = c.isWhitespace() || Character.isSpaceChar(c)

    /** Whether [token], a run of text with no white space in it, is an address. */
    fun isAddress(token: CharSequence): Boolean {
        var other = false
        for (c in token) {
            if (c == '@' || c == '＠' || c == '﹫') {
                if (other) return true
            } else {
                other = true
            }
        }
        return false
    }

    /** Whether the last token of [text], the text after its last white space, is an address. */
    fun endsWithAddress(text: CharSequence): Boolean {
        var start = text.length
        while (start > 0 && !isSpace(text[start - 1])) start--
        return isAddress(text.subSequence(start, text.length))
    }

    /**
     * Whether the token the cursor (or the selection, [selStart] to [selEnd]) of the field [text] is in or at the end of
     * is an address: the text before the cursor back to the white space and the text after it up to the next. A token
     * longer than [MAX_SCAN] either way is taken for one, in doubt.
     */
    fun around(text: CharSequence, selStart: Int, selEnd: Int): Boolean {
        val from = minOf(selStart, selEnd).coerceIn(0, text.length)
        val to = maxOf(selStart, selEnd).coerceIn(0, text.length)
        var a = from
        while (a > 0 && !isSpace(text[a - 1])) {
            if (from - a >= MAX_SCAN) return true
            a--
        }
        var b = to
        while (b < text.length && !isSpace(text[b])) {
            if (b - to >= MAX_SCAN) return true
            b++
        }
        return isAddress(StringBuilder(b - a).append(text, a, from).append(text, to, b))
    }
}
