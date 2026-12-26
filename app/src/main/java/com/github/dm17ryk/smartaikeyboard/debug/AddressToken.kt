package com.github.dm17ryk.smartaikeyboard.debug

/**
 * What counts as an e-mail address for the debug log (#662), in one place, free of Android types: the log's mask
 * ([LogMask]), the keyboard's flag on its events and the words it reads context from all use this rule.
 *
 * A token is a run of text with no white space in it. It is an address when it holds an `@` (`@`, `＠`, `﹫`) with a letter,
 * a digit, a combining mark, a star or a symbol of a local part (`_`, `-`, `+`, ..., see [isLocalSymbol]) somewhere before it;
 * what is after the `@` and which characters make the rest (`_`, `。` `．` `｡`, quotes, a zero-width non-joiner) does not matter.
 * A token whose right side is still empty counts (the domain is being typed). A token that has none of those before its `@` is a
 * mention (`@name`, `(@name)`, `"@name"`, `**@name**`, `_@name_`) or a domain typed before its local part: it stays readable, and
 * so does a lone `@`. The stars are the ones the user's Never suggest words leave of a local part; a token wrapped in stars,
 * underscores, tildes or backticks from both ends (`**@name**`, `_@name_`) is emphasis, not a local part.
 *
 * In a run of Chinese, Japanese, Thai, Lao, Khmer or Myanmar text, written without spaces, the address is only the part of the
 * token around its `@` that is in other characters ([spans], #742): "邮箱anna@site.com请" holds the address "anna@site.com".
 */
object AddressToken {
    /** How far from the cursor the token around it is read on each side; a longer token is looked at in the part that was read. */
    const val MAX_SCAN = 300

    /** White space, also the no-break and other space characters. */
    fun isSpace(c: Char): Boolean = c.isWhitespace() || Character.isSpaceChar(c)

    /** The at sign, its fullwidth form and its small form. */
    fun isAt(c: Char): Boolean = c == '@' || c == '＠' || c == '﹫'

    /** A character that can be part of a local part: a letter or digit of any script, a combining mark, a number sign, a star. */
    internal fun isLocalPartChar(cp: Int): Boolean {
        if (Character.isLetterOrDigit(cp) || cp == '*'.code) return true
        return when (Character.getType(cp)) {
            Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt(),
            Character.LETTER_NUMBER.toInt(), Character.OTHER_NUMBER.toInt() -> true
            else -> false
        }
    }

    /**
     * A symbol a local part may be made of alone (`_@site.com`, `-@site.com`, #742): those of RFC 5322 but the quote, the dot,
     * `!` and `?`, which also stand right before a mention ("'@name'", "hi!@name").
     */
    fun isLocalSymbol(cp: Int): Boolean = cp < ASCII && LOCAL_SYMBOLS.indexOf(cp.toChar()) >= 0

    /** Marks that wrap a word for emphasis or code: around a mention they are no local part (`**@name**`, `_@name_`). */
    private fun isWrapper(c: Char): Boolean = WRAPPERS.indexOf(c) >= 0

    /** Whether [token], a run of text with no white space in it, is an address. */
    fun isAddress(token: CharSequence): Boolean = isAddress(token, 0, token.length)

    /** Whether the token from [start] to [end] of [text] is an address; read in place. */
    private fun isAddress(text: CharSequence, start: Int, end: Int): Boolean {
        var local = false
        var letters = false
        var i = start
        while (i < end) {
            val cp = Character.codePointAt(text, i)
            if (cp < Character.MIN_SUPPLEMENTARY_CODE_POINT && isAt(cp.toChar())) {
                // Wrapping marks alone before the `@`, and at the end too, are emphasis ("**@name**", "_@name_").
                if (letters || (local && !isEmphasis(text, i, end))) return true
            } else if (cp < ASCII && isWrapper(cp.toChar())) {
                local = true
            } else if (isLocalPartChar(cp) || isLocalSymbol(cp)) {
                local = true
                letters = true
            }
            i += Character.charCount(cp)
        }
        return false
    }

    /** `**@name**`: wrapping marks on both sides of a plain name after the `@` at [at], with no dot or such mark in the name. */
    private fun isEmphasis(text: CharSequence, at: Int, end: Int): Boolean {
        var last = end
        while (last > at + 1 && isWrapper(text[last - 1])) last--
        if (last == end || last == at + 1) return false
        for (j in at + 1 until last) if (isWrapper(text[j]) || text[j] == '.') return false
        return true
    }

    /** A letter of a script written without spaces between its words: Chinese, Japanese, Thai, Lao, Khmer, Myanmar. */
    private fun isSpaceless(cp: Int): Boolean = when (Character.UnicodeScript.of(cp)) {
        Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.THAI, Character.UnicodeScript.LAO, Character.UnicodeScript.KHMER, Character.UnicodeScript.MYANMAR -> true
        else -> false
    }

    /**
     * Each address in the token from [start] to [end] of [text], as its start and end, to [found]; [found] returns false to stop.
     * The whole token when it has no letter of a script written without spaces ([isSpaceless]). With one, each side of an `@`
     * reaches only over the other characters next to it: "邮箱anna@site.com请" holds "anna@site.com", and "的(@name)" a mention.
     * A side that has such a letter right at the `@` ("张三@例子.中国") may be all Chinese, and reaches to the end of the token.
     */
    private inline fun spans(text: CharSequence, start: Int, end: Int, found: (Int, Int) -> Boolean) {
        var from = start
        var i = start
        while (i < end) {
            if (!isAt(text[i])) {
                i++
                continue
            }
            val a = leftEdge(text, from, i)
            val b = rightEdge(text, i, end)
            if (isAddress(text, a, b)) {
                if (!found(a, b)) return
                from = b
                i = b
            } else {
                i++
            }
        }
    }

    private fun leftEdge(text: CharSequence, from: Int, at: Int): Int {
        if (at > from && isSpaceless(Character.codePointBefore(text, at))) return from
        var a = at
        while (a > from) {
            val cp = Character.codePointBefore(text, a)
            if (isSpaceless(cp)) break
            a -= Character.charCount(cp)
        }
        return a
    }

    private fun rightEdge(text: CharSequence, at: Int, end: Int): Int {
        var b = at + 1
        if (b < end && isSpaceless(Character.codePointAt(text, b))) return end
        while (b < end) {
            val cp = Character.codePointAt(text, b)
            if (isSpaceless(cp)) break
            b += Character.charCount(cp)
        }
        return b
    }

    /** Calls [hide] with the start and end of every address in [text] ([spans]), token by token. */
    fun forEachAddress(text: CharSequence, hide: (Int, Int) -> Unit) {
        if (!hasAtSign(text)) return
        forEachToken(text) { s, e ->
            spans(text, s, e) { a, b ->
                hide(a, b)
                true
            }
            true
        }
    }

    /** Calls [token] with the start and end of each token of [text] until it returns false. */
    private inline fun forEachToken(text: CharSequence, token: (Int, Int) -> Boolean) {
        var i = 0
        while (i < text.length) {
            if (isSpace(text[i])) {
                i++
                continue
            }
            var j = i
            while (j < text.length && !isSpace(text[j])) j++
            if (!token(i, j)) return
            i = j
        }
    }

    private fun hasAtSign(text: CharSequence): Boolean {
        for (i in 0 until text.length) if (isAt(text[i])) return true
        return false
    }

    /** Whether the token from [start] to [end] of [text] holds an address that reaches [at], from inside or at either end. */
    private fun addressAt(text: CharSequence, start: Int, end: Int, at: Int): Boolean {
        var hit = false
        spans(text, start, end) { a, b ->
            if (at in a..b) hit = true
            !hit && b <= at
        }
        return hit
    }

    /** Whether the last token of [text], the text after its last white space, ends with an address. */
    fun endsWithAddress(text: CharSequence): Boolean {
        var start = text.length
        while (start > 0 && !isSpace(text[start - 1])) start--
        var ends = false
        spans(text, start, text.length) { _, b ->
            ends = b == text.length
            true
        }
        return ends
    }

    /**
     * Whether the cursor (or the selection, [selStart] to [selEnd]) of the field [text] is in an address or at one of its ends:
     * the token around it is the text before the cursor back to the white space and the text after it up to the next, [MAX_SCAN]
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
        val token = StringBuilder(b - a).append(text, a, from).append(text, to, b)
        return addressAt(token, 0, token.length, from - a)
    }

    /**
     * Whether any token of [text] holds an address: a field that held an address once, seen from its text. Read in place,
     * and only when [text] has an at sign at all: this runs on each change of the field (#742).
     */
    fun hasAddress(text: CharSequence): Boolean {
        if (!hasAtSign(text)) return false
        var found = false
        forEachToken(text) { s, e ->
            spans(text, s, e) { _, _ ->
                found = true
                false
            }
            !found
        }
        return found
    }

    private const val ASCII = 0x80
    private const val LOCAL_SYMBOLS = "_-+=#$%&^~|{}/`"
    private const val WRAPPERS = "*_~`"
}
