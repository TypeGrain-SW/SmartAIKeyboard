package com.github.dm17ryk.smartaikeyboard.debug

/**
 * What counts as an e-mail address for the debug log (#662), in one place, free of Android types: the log's mask
 * ([LogMask]), the keyboard's flag on its events and the words it reads context from all use this rule.
 *
 * A token is a run of text with no white space in it. It is an address when it holds an `@` (`@`, `＠`, `﹫`) with a letter,
 * a digit, a combining mark or a star somewhere before it; what is after the `@` and which characters make the rest (`_`,
 * `。` `．` `｡`, quotes, a zero-width non-joiner) does not matter. A token whose right side is still empty counts (the domain is
 * being typed). A token that has none of those before its `@` is a mention (`@name`, `(@name)`, `"@name"`, `**@name**`) or a
 * domain typed before its local part: it stays readable, and so does a lone `@`. The stars are the ones the user's Never suggest
 * words leave of a local part; a token wrapped in stars from both ends (`**@name**`) is emphasis, not a local part.
 */
object AddressToken {
    /** How far from the cursor the token around it is read on each side; a longer token is looked at in the part that was read. */
    const val MAX_SCAN = 300

    /** White space, also the no-break and other space characters. */
    fun isSpace(c: Char): Boolean = c.isWhitespace() || Character.isSpaceChar(c)

    private fun isAt(c: Char): Boolean = c == '@' || c == '＠' || c == '﹫'

    /** A character that can be part of a local part: a letter or digit of any script, a combining mark, a number sign, a star. */
    internal fun isLocalPartChar(cp: Int): Boolean {
        if (Character.isLetterOrDigit(cp) || cp == '*'.code) return true
        return when (Character.getType(cp)) {
            Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt(),
            Character.LETTER_NUMBER.toInt(), Character.OTHER_NUMBER.toInt() -> true
            else -> false
        }
    }

    /** Whether [token], a run of text with no white space in it, is an address. */
    fun isAddress(token: CharSequence): Boolean {
        var local = false
        var letters = false
        var i = 0
        while (i < token.length) {
            val cp = Character.codePointAt(token, i)
            if (cp < Character.MIN_SUPPLEMENTARY_CODE_POINT && isAt(cp.toChar())) {
                // Stars alone before the `@`, and stars at the end too, are emphasis ("**@name**").
                if (letters || (local && !isEmphasis(token, i))) return true
            } else if (isLocalPartChar(cp)) {
                local = true
                if (cp != '*'.code) letters = true
            }
            i += Character.charCount(cp)
        }
        return false
    }
    /** `**@name**`: stars on both sides of a plain name after the `@`, with no dot or star of Never suggest in it. */
    private fun isEmphasis(token: CharSequence, at: Int): Boolean {
        var end = token.length
        while (end > at + 1 && token[end - 1] == '*') end--
        if (end == token.length || end == at + 1) return false
        for (j in at + 1 until end) if (token[j] == '*' || token[j] == '.') return false
        return true
    }

    /** Whether the last token of [text], the text after its last white space, is an address. */
    fun endsWithAddress(text: CharSequence): Boolean {
        var start = text.length
        while (start > 0 && !isSpace(text[start - 1])) start--
        return isAddress(text.subSequence(start, text.length))
    }

    /**
     * Whether the token the cursor (or the selection, [selStart] to [selEnd]) of the field [text] is in or at the end of
     * is an address: the text before the cursor back to the white space and the text after it up to the next, [MAX_SCAN]
     * characters each way at most. A token longer than that (Chinese or Thai text with no spaces, a long link) is not an address
     * by its length: the part that was read is looked at, for an `@` in it.
     */
    fun around(text: CharSequence, selStart: Int, selEnd: Int): Boolean {
        val from = minOf(selStart, selEnd).coerceIn(0, text.length)
        val to = maxOf(selStart, selEnd).coerceIn(0, text.length)
        var a = from
        while (a > 0 && from - a < MAX_SCAN && !isSpace(text[a - 1])) a--
        var b = to
        while (b < text.length && b - to < MAX_SCAN && !isSpace(text[b])) b++
        return isAddress(StringBuilder(b - a).append(text, a, from).append(text, to, b))
    }

    /** Whether any token of [text] is an address: a field that held an address once, seen from its text. */
    fun hasAddress(text: CharSequence): Boolean {
        var i = 0
        while (i < text.length) {
            if (isSpace(text[i])) {
                i++
                continue
            }
            var j = i
            while (j < text.length && !isSpace(text[j])) j++
            if (isAddress(text.subSequence(i, j))) return true
            i = j
        }
        return false
    }
}
