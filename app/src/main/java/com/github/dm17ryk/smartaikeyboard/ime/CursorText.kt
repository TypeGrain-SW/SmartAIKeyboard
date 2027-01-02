package com.github.dm17ryk.smartaikeyboard.ime

import android.text.InputType

/**
 * The text around the cursor, read from the editor once and shared by everything one key reads (#345).
 * Each read is a call into the app, about 15 ms in Telegram with power saving on, and a letter used to
 * read 7 to 10 times: the corrector's context, the strip, emoticons, emoji codes and Shift each asked.
 *
 * - Kept only [during] a key or a selection report, and forgotten when it ends: text the app changes
 *   itself between keys (a draft, autofill, its own formatting) is always read again.
 * - The first read takes a window of text ([BEFORE_WINDOW], [AFTER_WINDOW]); a reader that wants less
 *   gets the end of it, exactly what the editor would give, and one that wants more reads again.
 * - The keyboard's own edits in that time update it: a commit or composing text inserted at the cursor,
 *   a delete next to it. An edit whose result is not sure (a key event, a selection, an editor action,
 *   composing text that may not end at the cursor) forgets the text, and the next reader reads again.
 * - Shift's caps mode comes from the same text ([capsModeBefore]) when it can tell from it.
 *
 * The composing text's length is followed across keys too, from the keyboard's own edits: an insert
 * that replaces it is only modelled while that length is known. Main thread only.
 */
class CursorText(
    /**
     * Text is selected in the field as the keyboard's edits left it (#367): the first read of a key
     * then takes the selected text with the text on both sides of it, in one read ([Around]).
     */
    private val selectionExpected: () -> Boolean = { false },
) {
    /** Text on one side of the cursor as read: null when the editor gave none; [whole]: nothing more there. */
    private class Side(val text: String?, val whole: Boolean)

    /** The text around and inside the selection as one read gave it (getSurroundingText): the selection is [selStart] to [selEnd] of [text]. */
    class Around(val text: String, val selStart: Int, val selEnd: Int)

    private var depth = 0
    private var before: Side? = null
    private var after: Side? = null
    /** An edit of the text was sent in this key or report: the text kept is what that edit leaves, not what was read. */
    private var edited = false

    /** The selected text, read with the text around it ([Around]) before this key's first edit; null when not read so. */
    var selectedRead: String? = null
        private set

    /**
     * How many characters of composing text the editor has: 0 for none, null when not known. A new
     * field starts with none: the system finishes composing text when it closes a connection.
     */
    private var composing: Int? = 0

    /** The composing text ends at the cursor: an edit of this key put it there, or the cursor was checked. */
    private var composingAtCursor = false

    /** How many characters of composing text the editor has, as the keyboard's own edits tell: 0 for none, null when not known. */
    val composingLength: Int? get() = composing

    /**
     * Asks the language's list whether a word and its period are a short form after which a lower-case word
     * follows (marked " ~" in the list, #801, see [capsModeBefore]); null where nothing is asked, as in a test.
     * Without a list loaded yet the service answers false: every period ends a sentence, as it always did.
     */
    var lowerAfterShortForm: ((String, Boolean) -> Boolean)? = null

    /** True while a key or a selection report is handled: reads are shared. */
    val active: Boolean get() = depth > 0

    /** True while a key or a selection report is handled and has sent no edit of the text yet. */
    val unedited: Boolean get() = active && !edited

    /** Runs [block] with reads shared; the text is forgotten when the outermost call ends. */
    fun <T> during(block: () -> T): T {
        if (depth == 0) {
            forget()
            edited = false
        }
        depth++
        try {
            return block()
        } finally {
            depth--
            if (depth == 0) forget()
        }
    }

    /** The editor may have changed (a selection report): the next reader reads again. */
    fun forget() {
        before = null
        after = null
        selectedRead = null
        composingAtCursor = false
    }

    private fun markEdited() {
        edited = true
        selectedRead = null
    }

    /**
     * Whether the editor gives the selected text with the text around it in one read ([Around]): null
     * until found out ([learnSurrounding]), outside the keys. Kept for one field only ([fieldStarted]):
     * two fields of one app may be different editors (#381). A key asks for it only where it is given,
     * so it never spends a read on an editor that gives none (#345).
     */
    var surroundingGiven: Boolean? = null
        private set

    /**
     * Reads give null now without asking the editor (#782, [ReadLimit.refusing]): a null then says
     * nothing about what the editor gives.
     */
    var readsRefused: () -> Boolean = { false }

    /** Finds out [surroundingGiven], once for a field, between keys: [probe] asks the editor for it. */
    fun learnSurrounding(probe: () -> Boolean) {
        if (surroundingGiven != null || active) return
        val given = probe()
        if (given || !readsRefused()) surroundingGiven = given
    }

    /** A new field: nothing is known of its text or whether it gives surrounding text, and it has no composing text yet. */
    fun fieldStarted() {
        forget()
        composing = 0
        surroundingGiven = null
    }

    /** Up to [n] characters before the cursor, as getTextBeforeCursor(n, 0) gives them; [read] asks the editor. */
    fun before(n: Int, read: (Int) -> CharSequence?, around: (() -> Around?)? = null): CharSequence? {
        if (!active || n < 0) return read(n)
        readAround(around)
        val side = before?.takeIf { it.serves(n) } ?: readSide(n, BEFORE_WINDOW, read).also { before = it }
        return side.text?.takeLast(n)
    }

    /** Up to [n] characters after the cursor, as getTextAfterCursor(n, 0) gives them; [read] asks the editor. */
    fun after(n: Int, read: (Int) -> CharSequence?, around: (() -> Around?)? = null): CharSequence? {
        if (!active || n < 0) return read(n)
        readAround(around)
        val side = after?.takeIf { it.serves(n) } ?: readSide(n, AFTER_WINDOW, read).also { after = it }
        return side.text?.take(n)
    }

    /**
     * The caps mode at the cursor, like getCursorCapsMode([reqModes]) gives it, except that emoji after
     * a sentence end do not hide it (#642): worked out from the text before the cursor when that text
     * tells, outside a key as well (the editor's own answer does not skip emoji); otherwise [readCaps]
     * asks the editor. [readBefore] reads that text when this key has not read it yet.
     */
    fun capsMode(reqModes: Int, readBefore: (Int) -> CharSequence?, readCaps: () -> Int, around: (() -> Around?)? = null): Int {
        if (!active) {
            if (reqModes and (CAP_WORDS or CAP_SENTENCES) == 0) return readCaps()
            val text = readBefore(BEFORE_WINDOW) ?: return readCaps()
            return capsModeBefore(text, text.length < BEFORE_WINDOW, reqModes, lowerAfterShortForm) ?: readCaps()
        }
        readAround(around)
        val side = before ?: readSide(BEFORE_WINDOW, BEFORE_WINDOW, readBefore).also { before = it }
        val text = side.text ?: return readCaps()
        return capsModeBefore(text, side.whole, reqModes, lowerAfterShortForm) ?: readCaps()
    }

    /**
     * Whether what this key read around the cursor, before its first edit, is the text of [state] around
     * its selection (#367): false when it differs (the app changed the field since), null when the key
     * read nothing yet or has already edited. Only both sides of the selection are compared; the selected
     * text, when it was read with them, is [selectedRead].
     */
    fun agrees(state: FieldState): Boolean? {
        if (!active || edited) return null
        val b = before?.takeIf { it.text != null }
        val a = after?.takeIf { it.text != null }
        if (b == null && a == null) return null
        val text = state.text
        if (b != null) {
            val read = b.text!!
            // The end of the text before the selection; all of it when the editor had no more.
            val ok = (if (b.whole) state.selStart == read.length else state.selStart >= read.length) &&
                text.regionMatches(state.selStart - read.length, read, 0, read.length)
            if (!ok) return false
        }
        if (a != null) {
            val read = a.text!!
            val rest = text.length - state.selEnd
            val ok = (if (a.whole) rest == read.length else rest >= read.length) && text.regionMatches(state.selEnd, read, 0, read.length)
            if (!ok) return false
        }
        return true
    }

    private fun Side.serves(n: Int): Boolean = text == null || n <= text.length || whole

    /**
     * With text selected ([selectionExpected]), the first read of a key, before its first edit, takes
     * both sides of the selection and the selected text in one ([around]): the selected text is checked
     * too (#367) without a read more (#345). Nothing is read where the editor gives no such read
     * ([surroundingGiven]: not found out yet, or not given, as before Android 12).
     */
    fun readAround(around: (() -> Around?)?) {
        if (active) readAroundNow(around)
    }

    private fun readAroundNow(around: (() -> Around?)?) {
        if (around == null || !selectionExpected()) return
        takeAround(AFTER_WINDOW, around)
    }

    /**
     * Whether text is selected now, as the editor says (#838): from this key's first read, taken with the
     * selected text and the text on both sides of it in one ([around], up to [afterWindow] characters after
     * it), which this key's readers then share, so no read is added. Null when that is not known so: not
     * during a key, after its first edit or its first read made otherwise, where the editor gives no such
     * read, or when the read is refused.
     */
    fun selectionNow(afterWindow: Int, around: () -> Around?): Boolean? {
        if (!active) return null
        selectedRead?.let { return it.isNotEmpty() }
        return if (takeAround(afterWindow, around)) selectedRead!!.isNotEmpty() else null
    }

    /** This key's first read made by [around], before its first edit; false when it was not made so. */
    private fun takeAround(afterWindow: Int, around: () -> Around?): Boolean {
        if (surroundingGiven != true || edited || before != null || after != null) return false
        val read = around()
        if (read == null) {
            if (!readsRefused()) surroundingGiven = false
            return false
        }
        val a = minOf(read.selStart, read.selEnd)
        val b = maxOf(read.selStart, read.selEnd)
        if (a < 0 || b > read.text.length) return false
        // Fewer characters than asked for: nothing more there, as [readSide] takes it.
        before = Side(read.text.substring(0, a), whole = a < BEFORE_WINDOW)
        after = Side(read.text.substring(b), whole = read.text.length - b < afterWindow)
        selectedRead = read.text.substring(a, b)
        return true
    }

    private fun readSide(n: Int, window: Int, read: (Int) -> CharSequence?): Side {
        val want = maxOf(n, window)
        val text = read(want)?.toString()
        return Side(text, whole = text != null && text.length < want)
    }

    // ------------------------------------------------------------------ the keyboard's own edits

    /** commitText([text], [newCursorPosition]) was sent: it replaces the composing text, if any. */
    fun committed(text: CharSequence, newCursorPosition: Int) {
        markEdited()
        replaceComposing(text.toString(), newCursorPosition)
        composing = 0
        composingAtCursor = false
    }

    /** setComposingText([text], [newCursorPosition]) was sent: it replaces the composing text, if any. */
    fun composed(text: CharSequence, newCursorPosition: Int) {
        markEdited()
        replaceComposing(text.toString(), newCursorPosition)
        composing = text.length
        composingAtCursor = active && newCursorPosition == 1
    }

    /**
     * The edit puts [text] in place of the composing text, the cursor right after it. Known only when
     * there is no composing text (it goes in at the cursor, in place of any selection) or the composing
     * text ends at the cursor; the text after the cursor stays as it was.
     */
    private fun replaceComposing(text: String, newCursorPosition: Int) {
        val replaced = composing
        val known = newCursorPosition == 1 && replaced != null && (replaced == 0 || composingAtCursor)
        if (!known) {
            before = null
            after = null
            return
        }
        val side = before ?: return
        val old = side.text ?: return
        before = if (replaced!! <= old.length) Side(old.dropLast(replaced) + text, side.whole) else null
    }

    /** deleteSurroundingText([beforeLength], [afterLength]) was sent. */
    fun deleted(beforeLength: Int, afterLength: Int) {
        markEdited()
        // With composing text the editor deletes around it, not around the cursor: read again.
        if (composing != 0 || beforeLength < 0 || afterLength < 0) {
            before = null
            after = null
            return
        }
        before = before?.shortened(beforeLength) { it.dropLast(beforeLength) }
        after = after?.shortened(afterLength) { it.drop(afterLength) }
    }

    /** [count] characters gone from this side: null (read again) when it had fewer and may go on further. */
    private inline fun Side.shortened(count: Int, cut: (String) -> String): Side? {
        val old = text ?: return this
        return if (count <= old.length || whole) Side(cut(old), whole) else null
    }

    /**
     * finishComposingText() was sent: the text stays, none of it composing. Not an edit of the text: what
     * the key reads after it is still the field before its first edit, so it is checked against what the
     * keyboard expects (#381); else a Delete of a word right after the app changed it would take the
     * app's change away unseen.
     */
    fun finishedComposing() {
        composing = 0
        composingAtCursor = false
    }

    /** setComposingRegion was sent: the text stays, as for [finishedComposing]; which of it is composing is not known here. */
    fun regionSet() {
        composing = null
        composingAtCursor = false
    }

    /**
     * The [count] characters right before the cursor were made the composing text, the cursor checked
     * to be where the region was marked (see [regionCursor]). The text stays, as for [finishedComposing].
     */
    fun composingBefore(count: Int) {
        composing = count
        composingAtCursor = active
    }

    /**
     * This key, before its first edit, found the word being typed, [length] characters, right before the
     * cursor, and the keyboard's own edits left that many characters composing (#392): the composing
     * text is taken to end at the cursor, so an edit that replaces it keeps the text read up to date, and
     * the key's readers after it are served from the one read (#345). A tap whose report is still on its
     * way, right after the same letters elsewhere, cannot be told from it; any other tap can.
     */
    fun composingFound(length: Int) {
        if (active && !edited && length > 0 && composing == length && before?.text != null) composingAtCursor = true
    }

    /**
     * An edit whose result is not modelled was sent: a key event, a selection, an editor action, a
     * paste. The text is read again; composing text the editor had stays unknown, and none stays none.
     */
    fun unknownEdit() {
        markEdited()
        before = null
        after = null
        if (composing != 0) composing = null
        composingAtCursor = false
    }

    companion object {
        /**
         * How much text before the cursor the first read of a key takes: more than any reader of a key
         * wants (the corrector's and the phrases' context, a word picked up again, emoticons), so one
         * read serves them all.
         */
        const val BEFORE_WINDOW = 256
        /** Likewise after the cursor: a character, the rest of a word, an emoji sequence. */
        const val AFTER_WINDOW = 64
    }
}

/**
 * The caps mode at the end of [text], the text before the cursor, as TextUtils.getCapsMode works it
 * out (and so the editor's getCursorCapsMode), with one difference (#642): emoji, the spaces among
 * them and any closing marks around them are skipped back to what stands before them, which decides
 * as if they were not there: a sentence end, or a line or field start (a capital), else none. Emoji
 * alone end no sentence. Null when the answer depends on text before [text]: [whole] false, and the
 * rule looks back to its first character.
 */
internal fun capsModeBefore(
    text: CharSequence,
    whole: Boolean,
    reqModes: Int,
    /**
     * Whether the word (as written, whether its first letter is a capital) followed by a period is a short
     * form a lower-case word follows ([Corrector.lowerFollowsShortForm]), so no sentence starts after it; null
     * where nothing is asked: such a period ends the sentence, as it always did.
     */
    lowerAfterShortForm: ((String, Boolean) -> Boolean)? = null,
): Int? {
    var mode = 0
    if (reqModes and CAP_CHARACTERS != 0) mode = mode or CAP_CHARACTERS
    if (reqModes and (CAP_WORDS or CAP_SENTENCES) == 0) return mode
    // Back over opening punctuation.
    var i = text.length
    while (i > 0 && isOpening(text[i - 1])) i--
    // The start of a paragraph, maybe after spaces.
    var j = i
    while (j > 0 && (text[j - 1] == ' ' || text[j - 1] == '\t')) j--
    if (j == 0) return if (whole) mode or CAP_WORDS else null
    if (text[j - 1] == '\n') return mode or CAP_WORDS
    // Or the start of a word, when only that is asked.
    if (reqModes and CAP_SENTENCES == 0) return if (i != j) mode or CAP_WORDS else mode
    // A sentence starts only after a space.
    if (i == j) return mode
    // Back over emoji (and the spaces between them), and the closing marks around them, to what stands
    // before them (#642).
    var emoji = false
    while (true) {
        val noEmoji = skipEmojiBack(text, j, whole)
        var c = noEmoji
        // Marks around the emoji, opening ones too ("(😀 👍)"), once an emoji is in sight.
        while (c > 0 && (isClosing(text[c - 1]) || ((emoji || noEmoji != j) && isOpening(text[c - 1])))) c--
        if (noEmoji != j) {
            emoji = true
            while (c > 0 && (text[c - 1] == ' ' || text[c - 1] == '\t')) c--
        }
        if (c == j) break
        j = c
    }
    if (emoji) {
        // As without the emoji, except that a line or the field starting there is a sentence start.
        if (j == 0) return if (whole) mode or CAP_WORDS else null
        if (text[j - 1] == '\n') return mode or CAP_WORDS
    }
    if (j == 0) return if (whole) mode else null
    val end = text[j - 1]
    if (end != '.' && end != '?' && end != '!' && end != '؟' && end != '۔') return mode
    if (end == '.') {
        // A period in a word with another period ("e.g.") is an abbreviation.
        var k = j - 2
        while (k >= 0) {
            val c = text[k]
            if (c == '.') return mode
            if (!Character.isLetter(c)) break
            k--
        }
        if (k < 0 && !whole) return null
        // A short form a lower-case word follows ("тыс. ", "approx. ", #801) starts no sentence either; the list is asked
        // only here, after a period and a space, and only for a word short enough to be one.
        if (lowerAfterShortForm != null) {
            val word = text.subSequence(k + 1, j - 1)
            if (word.isNotEmpty() && word.length <= MAX_SHORT_FORM &&
                lowerAfterShortForm(word.toString(), word[0].isUpperCase())) return mode
        }
    }
    return mode or CAP_SENTENCES
}

/**
 * Whether a sentence starts at the end of [text], the text before a word, where auto caps starts one
 * ([capsModeBefore] asked for sentences): at the start of the field or a line, or after a sentence end
 * and a space, closing and opening marks included ("Да. \""), never after an abbreviation ("e.g. ").
 * Null when that depends on text before [text] ([whole] false).
 */
internal fun sentenceStartsAfter(text: CharSequence, whole: Boolean): Boolean? =
    capsModeBefore(text, whole, CAP_SENTENCES)?.let { it and (CAP_SENTENCES or CAP_WORDS) != 0 }

/**
 * [end] moved back over the emoji before it and the spaces among and before them: a whole sequence
 * counts as one (ZWJ joins, variation selectors, skin tones, keycaps, flags, tags). [end] itself when
 * no emoji is there, so text with no emoji reads as before, and an emoji alone ends no sentence: what
 * stands before them decides ([capsModeBefore]). A text that starts inside a surrogate pair ([whole]
 * false) is read as reaching its start.
 */
internal fun skipEmojiBack(text: CharSequence, end: Int, whole: Boolean = true): Int {
    var k = end
    var found = false
    while (k > 0) {
        if (k == 1 && !whole && Character.isLowSurrogate(text[0])) { // the rest of an emoji cut off at the window start
            found = true
            k = 0
            break
        }
        val cp = Character.codePointBefore(text, k)
        val next = text.getOrNull(k)
        when {
            isEmojiPart(cp, next) -> { found = true; k -= Character.charCount(cp) }
            found && isKeycapBase(cp, text, k) -> k--
            found && (cp == ' '.code || cp == '\t'.code) -> k--
            else -> break
        }
    }
    return if (found) k else end
}

/** A digit, "#" or "*" before U+20E3, or a variation selector and U+20E3: the base of a keycap emoji. */
private fun isKeycapBase(cp: Int, text: CharSequence, k: Int): Boolean {
    if (cp !in '0'.code..'9'.code && cp != '#'.code && cp != '*'.code) return false
    val next = text.getOrNull(k)
    return next == '\u20E3' || (next == '\uFE0F' && text.getOrNull(k + 1) == '\u20E3')
}

/** Code points that are emoji in themselves, below the emoji blocks: ©, ®, ‼, ⁉, ™, ℹ, arrows, ▪ ▶ ◀ ◻-◾, 〰, 〽, ㊗, ㊙. */
private val EMOJI_SYMBOLS: Set<Int> = buildSet {
    addAll(listOf(0xA9, 0xAE, 0x203C, 0x2049, 0x2122, 0x2139, 0x21A9, 0x21AA, 0x2934, 0x2935))
    addAll(listOf(0x25AA, 0x25AB, 0x25B6, 0x25C0, 0x3030, 0x303D, 0x3297, 0x3299))
    addAll(0x2194..0x2199)
    addAll(0x25FB..0x25FE)
}

private fun isEmojiPart(cp: Int, next: Char?): Boolean = when {
    cp == 0x200D || cp == 0xFE0F || cp == 0xFE0E || cp == 0x20E3 -> true // ZWJ, variation selectors, keycap
    cp in 0xE0020..0xE007F -> true // tags (subdivision flags)
    cp in 0x1F000..0x1FAFF -> true // the emoji blocks, also those an old Android does not know yet
    cp in EMOJI_SYMBOLS -> true
    // Any other non-ASCII symbol before an emoji variation selector, never a letter or digit (ASCII "#", "*" and digits are keycap bases: [isKeycapBase]).
    next == '\uFE0F' -> cp > 0x7F && !Character.isLetterOrDigit(cp) && !Character.isWhitespace(cp)
    else -> cp > 0xFF && Character.getType(cp) == Character.OTHER_SYMBOL.toInt()
}

private fun isOpening(c: Char): Boolean =
    c == '"' || c == '\'' || Character.getType(c) == Character.START_PUNCTUATION.toInt()

private fun isClosing(c: Char): Boolean =
    c == '"' || c == '\'' || Character.getType(c) == Character.END_PUNCTUATION.toInt()

/** The longest word asked of the short forms' list at a period ("approx", "напр"); a longer one is no short form. */
private const val MAX_SHORT_FORM = 12

/** TextUtils.CAP_MODE_*: the same values as these InputType flags. */
private const val CAP_CHARACTERS = InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
private const val CAP_WORDS = InputType.TYPE_TEXT_FLAG_CAP_WORDS
private const val CAP_SENTENCES = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
