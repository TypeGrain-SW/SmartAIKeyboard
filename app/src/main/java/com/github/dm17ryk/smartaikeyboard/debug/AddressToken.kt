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
 * In a run of Chinese, Japanese, Thai, Lao, Khmer or Myanmar text, written without spaces, the address ends before the text that
 * follows it and starts after a break before it ([spans], #742): "邮箱：anna@site.com请" holds the address "anna@site.com". A
 * break is only what no unquoted local part is made of (RFC 5322): "邮箱：anna!work@site.com" holds "anna!work@site.com". Where
 * that is not sure, the log hides more: "邮箱anna@site.com请" holds "邮箱anna@site.com", "anna@例子.中国" is one whole.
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

    /** Whether the token from [start] to [end] of [text] is an address; read in place, each character once or twice. */
    private fun isAddress(text: CharSequence, start: Int, end: Int): Boolean {
        var local = false
        var letters = false
        val trimmed = trimWrappers(text, start, end)
        var bad = -1
        var i = start
        while (i < end) {
            val cp = Character.codePointAt(text, i)
            if (cp < Character.MIN_SUPPLEMENTARY_CODE_POINT && isAt(cp.toChar())) {
                if (letters) return true
                if (local) {
                    // Wrapping marks alone before the `@`, and at the end too, are emphasis ("**@name**", "_@name_").
                    if (bad <= i) bad = nextWrapperOrDot(text, i + 1, end)
                    if (!isEmphasis(i, end, trimmed, bad)) return true
                }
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

    /** [end] less the wrapping marks right before it, no further back than [start]. */
    private fun trimWrappers(text: CharSequence, start: Int, end: Int): Int {
        var t = end
        while (t > start && isWrapper(text[t - 1])) t--
        return t
    }

    /** Where the first wrapping mark or dot from [from] on is in [text]; [end] for none. */
    private fun nextWrapperOrDot(text: CharSequence, from: Int, end: Int): Int {
        var j = from
        while (j < end && !isWrapper(text[j]) && text[j] != '.') j++
        return j
    }

    /**
     * `**@name**`: wrapping marks at the end of the token up to [end] ([trimmed]: where they start) and a plain name between
     * them and the `@` at [at], with no dot or such mark in it ([bad]: where the first one after the `@` is).
     */
    private fun isEmphasis(at: Int, end: Int, trimmed: Int, bad: Int): Boolean {
        val last = maxOf(trimmed, at + 1)
        return last != end && last != at + 1 && bad >= last
    }

    /** A letter of a script written without spaces between its words: Chinese, Japanese, Thai, Lao, Khmer, Myanmar. */
    private fun isSpaceless(cp: Int): Boolean = when (Character.UnicodeScript.of(cp)) {
        Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.THAI, Character.UnicodeScript.LAO, Character.UnicodeScript.KHMER, Character.UnicodeScript.MYANMAR -> true
        else -> false
    }

    /** A dot between the labels of a domain, also its ideographic and fullwidth forms. */
    private fun isDot(c: Char): Boolean = c == '.' || c == '。' || c == '．' || c == '｡'

    /** A dot that stands between the labels of a domain, not at the end of a sentence: `.` and its fullwidth form `．`. */
    private fun isLabelDot(c: Char): Boolean = c == '.' || c == '．'

    /**
     * Punctuation that joins the letters of one name when it stands between two of them, and is no break there (#742): a middle
     * dot ("安娜·李", "アンナ・リー", [isMiddleDot]), and an apostrophe between letters of scripts with spaces ("o’neil"; the
     * ASCII `'` is a symbol of a local part anyway, [isSoft]).
     */
    private fun isJoiner(cp: Int): Boolean = cp == '\''.code || cp == '’'.code || isMiddleDot(cp)

    /** The middle dots between the parts of a name in Chinese and Japanese. */
    private fun isMiddleDot(cp: Int): Boolean = cp == '·'.code || cp == '・'.code || cp == '‧'.code

    /**
     * A quote that opens and closes with the same mark: `"` and the fullwidth `＂` `＇`. Not `'`: an address may have it in its
     * local part ("o'neil@", [isSoft]).
     */
    private fun isStraightQuote(cp: Int): Boolean = cp == '"'.code || cp == '＂'.code || cp == '＇'.code

    /**
     * `!`, `?` and `'`: symbols of a local part (RFC 5322) that also end a sentence or quote a word, and stand right before a
     * mention ("你好!@name", "'@name'"). Between two characters of a local part they are part of it ("anna!work@", [isBreakAt]).
     */
    private fun isSoft(cp: Int): Boolean = cp == '!'.code || cp == '?'.code || cp == '\''.code

    /** A character a local part may go on with after a [isSoft] symbol: a letter, digit or mark, a symbol of a local part, a dot. */
    private fun isLocalNext(cp: Int): Boolean = isLocalPartChar(cp) || isLocalSymbol(cp) || isSoft(cp) || cp == '.'.code

    /** A bracket or quote that opens: "(", "[", "「", "“", "«" and the like. */
    private fun isOpening(cp: Int): Boolean = when (Character.getType(cp)) {
        Character.START_PUNCTUATION.toInt(), Character.INITIAL_QUOTE_PUNCTUATION.toInt() -> true
        else -> false
    }

    /** A bracket or quote that closes: ")", "]", "」", "”", "»" and the like. */
    private fun isClosing(cp: Int): Boolean = when (Character.getType(cp)) {
        Character.END_PUNCTUATION.toInt(), Character.FINAL_QUOTE_PUNCTUATION.toInt() -> true
        else -> false
    }

    /** A dot between labels with a letter or digit after it, at [j] of [text] before [end]: the right side looks like a domain. */
    private fun isDomainDot(text: CharSequence, j: Int, end: Int): Boolean =
        isLabelDot(text[j]) && j + 1 < end && isLocalPartChar(Character.codePointAt(text, j + 1))

    /**
     * Whether the code point [cp] at [j] of [text], before [end], is a break where text without spaces may end and an address
     * begin (#742): what no unquoted local part is made of ([isBreak]). A [isSoft] symbol is one only where a mention needs it:
     * right before an at sign ("你好!@name"), or with no character of a local part after it ("你好!"); between two characters of
     * a local part it is part of it ("邮箱：anna!work@site.com", "你好!anna@site.com" is hidden whole).
     */
    private fun isBreakAt(text: CharSequence, j: Int, end: Int, cp: Int): Boolean {
        if (!isSoft(cp)) return isBreak(cp)
        val k = j + Character.charCount(cp)
        if (k >= end) return true
        val next = Character.codePointAt(text, k)
        return next < Character.MIN_SUPPLEMENTARY_CODE_POINT && isAt(next.toChar()) || !isLocalNext(next)
    }

    /** Where the first break ([isBreakAt]) from [from] on in [text] is; [end] for none. */
    private fun breakFrom(text: CharSequence, from: Int, end: Int): Int {
        var j = from
        while (j < end) {
            val cp = Character.codePointAt(text, j)
            if (isBreakAt(text, j, end, cp)) return j
            j += Character.charCount(cp)
        }
        return end
    }

    /**
     * Where the first straight quote ([isStraightQuote]) no backslash escapes with an at sign right after it is, looked for from
     * [from] on in [text]: a quoted local part closes there ("a@b"@); [end] for none.
     */
    private fun quoteAtFrom(text: CharSequence, from: Int, end: Int): Int {
        var j = from
        var escaped = false
        while (j < end) {
            val cp = Character.codePointAt(text, j)
            val k = j + Character.charCount(cp)
            if (isStraightQuote(cp) && !escaped && k < end && isAt(text[k])) return j
            escaped = !escaped && cp == '\\'.code
            j += Character.charCount(cp)
        }
        return end
    }

    /**
     * Punctuation no unquoted local part is made of: `,` `:` `;` `<` `>` `(` `)` `[` `]` `"` `\`, and the punctuation of other
     * scripts ("：", "，", "（", "「"). Not a dot, an at sign, a star or another symbol of a local part; `!`, `?` and `'` only
     * where [isBreakAt] says so.
     */
    private fun isBreak(cp: Int): Boolean {
        if (cp == '<'.code || cp == '>'.code) return true
        if (cp < Character.MIN_SUPPLEMENTARY_CODE_POINT && (isDot(cp.toChar()) || isAt(cp.toChar()))) return false
        if (cp == '*'.code || isLocalSymbol(cp)) return false
        return when (Character.getType(cp)) {
            Character.START_PUNCTUATION.toInt(), Character.END_PUNCTUATION.toInt(), Character.INITIAL_QUOTE_PUNCTUATION.toInt(),
            Character.FINAL_QUOTE_PUNCTUATION.toInt(), Character.OTHER_PUNCTUATION.toInt() -> true
            else -> false
        }
    }

    /** Where the first dot of a domain ([isDomainDot]) from [from] on in [text] is; [end] for none. */
    private fun nextDomainDot(text: CharSequence, from: Int, end: Int): Int {
        var j = from
        while (j < end && !isDomainDot(text, j, end)) j++
        return j
    }

    /** Where the first code point from [from] on in [text] that [test] holds for starts; [end] for none. */
    private inline fun nextWhere(text: CharSequence, from: Int, end: Int, test: (Int) -> Boolean): Int {
        var j = from
        while (j < end) {
            val cp = Character.codePointAt(text, j)
            if (test(cp)) return j
            j += Character.charCount(cp)
        }
        return end
    }

    /**
     * Each address in the token from [start] to [end] of [text], as its start and end, to [found]; [found] returns false to stop.
     * The whole token when it has no letter of a script written without spaces ([isSpaceless]). With one, the log hides more
     * rather than less, as an address may be in such letters too ("张三123@例子.中国"):
     * - the left side reaches to the start of the token, or of the address before it ("邮箱anna@site.com"), unless a break
     *   ([isBreakAt]) stands before the `@`: then from the last such break on ("邮箱：anna@site.com", "你好(@name)", a mention).
     *   A break is only what no unquoted local part is made of: `!`, `?`, `'`, the dot and the other symbols of a local part are
     *   part of it between its characters ("邮箱：anna!work@site.com"; "你好!anna@site.com" is hidden whole). Right before the
     *   `@` such a symbol ("你好!@name") leaves a mention readable, unless letters of a script with spaces stand before it
     *   ("邮箱：anna!@name") or a domain follows ("你好!@site.com"): then the address starts at the break before it. Dots or such
     *   symbols alone after a break ("：.@site.com") are a local part when a domain follows. Quotes and brackets are followed
     *   apart from the punctuation in them: one closed right before the `@` holds the local part ("联系"张三"@site.com",
     *   "联系「张三」@site.com", "联系"a,b"@site.com", an escaped quote in it too), and so does one still open at the `@`
     *   ("联系"a,b@site.com"); an `@` in quotes that close later is part of the local part ("联系"a@b"@site.com"). A quoted local
     *   part starts at its quote, one in brackets after the bracket. A closing mark right before the `@` whose opening is not in
     *   the token (a space in the quotes) hides the token's text before it when a domain follows ("张 三"@site.com"); "你好"@name""
     *   stays a mention. A middle dot between two letters is no break ("安娜·李", [isJoiner]);
     * - the right side reaches to the end of the token when such a letter stands right after the `@` or after a `.` or `．`
     *   ("anna@例子.中国", "info@mail.张三.中国", "anna@site．中国", a label of the domain), or when a run of them is followed by a
     *   dot and a letter ("anna@shop商店.site.com"); else up to the first such letter ("anna@site.com请联系我", "anna@site.com。谢谢"),
     *   or to a break before it. A domain literal in brackets is hidden to its closing bracket at least ("anna@[192.168.0.1]请").
     *
     * One sweep over the token: what each side needs is kept as the sweep goes, or looked up ahead once and kept while it holds
     * (#742: a token of many at signs costs no more than its length).
     */
    private inline fun spans(text: CharSequence, start: Int, end: Int, found: (Int, Int) -> Boolean) {
        var from = start
        // What a local part is made of, seen since [from], and since the last break; dots and [isSoft] symbols since the last break.
        var fromLocal = false
        var fromLetters = false
        var cutLocal = false
        var cutLetters = false
        var cutSoft = false
        // Right after the last break since [from], and where the last letter of a script without spaces since then starts; -1 for none.
        var cut = -1
        var spaceless = -1
        // The break [cut] is after.
        var mark = -1
        // The break before it, and whether a letter of a local part stands between the two: for a [isSoft] symbol right before
        // the at sign ("邮箱：anna!@site.com").
        var prevCut = -1
        var prevCutLetters = false
        // The last letter, digit or symbol of a local part is of a script without spaces ("你好!@name").
        var lastSpaceless = false
        // The quote or bracket open now, apart from the punctuation inside it ("a,b"): how deep, its opening mark, where the
        // local part in it starts (at a quote, after a bracket), whether a letter of a local part is in it. And the one that
        // closed last: where it closed, where its local part started, whether that held such a letter ("张三"@, "a,b"@).
        var depth = 0
        var opening = -1
        var quoteFrom = -1
        var quoteLetters = false
        var closedAt = -1
        var closedFrom = -1
        var closedLetters = false
        // The code point before is a backslash that no backslash escapes: it escapes a quote ("a\"b"@, not "a\\"@).
        var escaped = false
        // The code point before is a letter, digit or mark of a local part: a joiner after it may join a name ([isJoiner]).
        var afterLocalChar = false
        var afterSpaceless = false
        // The straight quotes no backslash escapes since [from]: the first, the last and the one before it; whether an at sign
        // was taken for a character of a quoted local part that closes later.
        var firstQuote = -1
        var lastQuote = -1
        var prevQuote = -1
        var skipped = false
        // Looked up ahead: the first dot of a domain after an at sign ([isDomainDot]), the first quote right before an at sign
        // ([quoteAtFrom]), the bracket that closes a domain literal.
        var nextDomainDot = -1
        var nextQuoteAt = -1
        var nextLiteralEnd = -1
        // Where the run of letters of a script without spaces at [runFor] ends, looked up once for it.
        var runFor = -1
        var runEnd = -1
        // Looked up ahead from a point on: the first letter of a script without spaces, the first break, the first wrapping mark or
        // dot. Each is right for any later point before it, so it is looked up again only once the sweep passes it.
        var nextSpaceless = -1
        var nextBreak = -1
        var nextBad = -1
        // The end of the span last looked at, and where the wrapping marks right before it start.
        var trimmedFor = -1
        var trimmed = -1
        var i = start
        while (i < end) {
            val cp = Character.codePointAt(text, i)
            val n = Character.charCount(cp)
            if (cp < Character.MIN_SUPPLEMENTARY_CODE_POINT && isAt(cp.toChar())) {
                // No address is made of a break: with a letter of a script without spaces before the `@`, it starts after the last one.
                val afterCut = spaceless >= 0 && cut >= 0
                // A quoted local part closed right before the at sign ("a,b"@, ""a"@): it opened at the quote before, which may
                // stand anywhere after the first one since [from] (a quote of the text around it, "邮箱"\"a\"@"): from that one on.
                val quotedHere = cut == i && isStraightQuote(mark) && lastQuote == i - Character.charCount(mark) && prevQuote >= 0
                if (!quotedHere && firstQuote >= 0) {
                    // A quote before and a quoted local part closing later ("a@b"@site.com): a character of the local part, as
                    // the grammar has it.
                    if (nextQuoteAt <= i) nextQuoteAt = quoteAtFrom(text, i + n, end)
                    if (nextQuoteAt < end) {
                        skipped = true
                        quoteLetters = true
                        afterLocalChar = false
                        afterSpaceless = false
                        escaped = false
                        i += n
                        continue
                    }
                }
                // A local part in brackets (「张三」@): the bracket closed right before the at sign holds it, whatever punctuation
                // is in it.
                val closedHere = afterCut && !quotedHere && cut == i && closedAt == i && closedLetters
                // An at sign in a quote or bracket still open ("a,b@", 「anna@): the local part may begin anywhere in it.
                val inQuote = afterCut && !quotedHere && !closedHere && depth > 0 && quoteLetters
                val plain = afterCut && !quotedHere && !closedHere && !inQuote
                // A symbol of a local part right before the at sign that also ends a sentence ("你好!@name", "anna!@site.com").
                val softHere = plain && cut == i && isSoft(mark)
                // A closing mark right before the at sign whose opening is not in the run (a space in the quotes, "张 三"@site.com),
                // letters before it: hidden when what follows looks like a domain. "你好"@bob"谢谢" is a mention.
                val unmatched = plain && !softHere && cut == i && !cutLocal && fromLetters &&
                    (isClosing(mark) || isStraightQuote(mark))
                // Dots or such symbols alone since the break (".@site.com"): a local part when a domain follows.
                val symbols = plain && !softHere && !unmatched && !cutLocal && cutSoft
                // Hidden only when a domain follows, or what is before the at sign makes it a local part.
                val special = quotedHere || softHere || unmatched || symbols
                val local = closedHere || inQuote || special || if (afterCut) cutLocal else fromLocal
                if (local) {
                    if (nextSpaceless <= i) nextSpaceless = nextWhere(text, i + 1, end, ::isSpaceless)
                    var b = if (nextSpaceless == i + 1 || nextSpaceless >= end) {
                        end
                    } else {
                        if (nextBreak <= i) nextBreak = breakFrom(text, i + 1, end)
                        if (runFor != nextSpaceless) {
                            runFor = nextSpaceless
                            runEnd = nextWhere(text, nextSpaceless, end) { !isSpaceless(it) }
                        }
                        when {
                            nextBreak < nextSpaceless -> nextBreak
                            // A label after a dot of a domain; "。" ends a sentence as often, and ends the address there.
                            isLabelDot(text[nextSpaceless - 1]) -> end
                            // Such letters glued into a label, a dot after them ("shop商店.example.com"): the domain goes on.
                            runEnd + 1 < end && isLabelDot(text[runEnd]) && isLocalPartChar(Character.codePointAt(text, runEnd + 1)) -> end
                            else -> nextSpaceless
                        }
                    }
                    // A domain literal ("anna@[192.168.0.1]"): to its closing bracket at least.
                    val literal = i + 1 < end && text[i + 1] == '['
                    if (literal) {
                        if (nextLiteralEnd <= i) nextLiteralEnd = nextWhere(text, i + 1, end) { it == ']'.code }
                        b = maxOf(b, if (nextLiteralEnd < end) nextLiteralEnd + 1 else end)
                    }
                    var address = closedHere || inQuote || !special && if (afterCut) cutLetters else fromLetters
                    if (special) {
                        if (nextDomainDot <= i) nextDomainDot = nextDomainDot(text, i + 1, end)
                        address = literal || nextDomainDot < b || softHere && prevCutLetters && !lastSpaceless ||
                            quotedHere && (skipped || lastQuote - prevQuote > 1)
                    } else if (!address) {
                        if (trimmedFor != b) {
                            trimmedFor = b
                            trimmed = trimWrappers(text, from, b)
                        }
                        if (nextBad <= i) nextBad = nextWrapperOrDot(text, i + 1, end)
                        address = !isEmphasis(i, b, trimmed, nextBad)
                    }
                    if (address) {
                        val a = when {
                            quotedHere -> if (afterCut) firstQuote else from
                            closedHere -> closedFrom
                            inQuote -> quoteFrom
                            unmatched -> from
                            softHere -> if (prevCut >= 0) prevCut else from
                            afterCut -> cut
                            else -> from
                        }
                        if (!found(a, b)) return
                        from = b
                        fromLocal = false
                        fromLetters = false
                        cutLocal = false
                        cutLetters = false
                        cutSoft = false
                        cut = -1
                        spaceless = -1
                        mark = -1
                        prevCut = -1
                        prevCutLetters = false
                        lastSpaceless = false
                        firstQuote = -1
                        lastQuote = -1
                        prevQuote = -1
                        skipped = false
                        depth = 0
                        opening = -1
                        quoteFrom = -1
                        quoteLetters = false
                        closedAt = -1
                        closedFrom = -1
                        closedLetters = false
                        escaped = false
                        afterLocalChar = false
                        afterSpaceless = false
                        i = b
                        continue
                    }
                }
                afterLocalChar = false
                afterSpaceless = false
            } else {
                // A middle dot between two letters joins a name ("安娜·李"), and so does an apostrophe between letters of scripts
                // with spaces ("o’neil"). One next to Chinese or Thai text quotes it ("他说’anna@site.com’").
                val joins = afterLocalChar && isJoiner(cp) && i + n < end && Character.codePointAt(text, i + n).let { next ->
                    isLocalPartChar(next) && (isMiddleDot(cp) || !afterSpaceless && !isSpaceless(next))
                }
                if (!joins && isBreakAt(text, i, end, cp)) {
                    prevCut = cut
                    prevCutLetters = cutLetters
                    cut = i + n
                    mark = cp
                    cutLocal = false
                    cutLetters = false
                    cutSoft = false
                    // The quote or bracket around: only its own closing mark ends it, not the punctuation in it ("a,b").
                    val closes = depth > 0 && if (isStraightQuote(opening)) cp == opening && !escaped else isClosing(cp)
                    when {
                        closes -> {
                            depth = if (isStraightQuote(opening)) 0 else depth - 1
                            if (depth == 0) {
                                closedAt = i + n
                                closedFrom = quoteFrom
                                closedLetters = quoteLetters
                                opening = -1
                            }
                        }
                        depth == 0 && (isOpening(cp) || isStraightQuote(cp)) -> {
                            depth = 1
                            opening = cp
                            // A quote is part of the local part it holds; a bracket is not.
                            quoteFrom = if (isStraightQuote(cp)) i else i + n
                            quoteLetters = false
                        }
                        depth > 0 && isOpening(cp) && !isStraightQuote(opening) -> depth++
                    }
                } else if (cp < ASCII && isWrapper(cp.toChar())) {
                    fromLocal = true
                    cutLocal = true
                } else if (joins || isLocalPartChar(cp) || isLocalSymbol(cp)) {
                    fromLocal = true
                    fromLetters = true
                    cutLocal = true
                    cutLetters = true
                    lastSpaceless = isSpaceless(cp)
                    if (depth > 0) quoteLetters = true
                } else if (isSoft(cp) || cp == '.'.code) {
                    cutSoft = true
                }
                if (isStraightQuote(cp) && !escaped) {
                    if (firstQuote < 0) firstQuote = i
                    prevQuote = lastQuote
                    lastQuote = i
                }
                // In quotes every character is part of the local part ("!"@site.com), as the grammar has it.
                if (depth > 0 && isStraightQuote(opening) && quoteFrom < i) quoteLetters = true
                afterSpaceless = isSpaceless(cp)
                if (afterSpaceless) spaceless = i
                afterLocalChar = isLocalPartChar(cp)
            }
            escaped = !escaped && cp == '\\'.code
            i += n
        }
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
