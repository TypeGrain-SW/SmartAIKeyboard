package com.github.dm17ryk.smartaikeyboard.ime

/**
 * What an undo or a pick teaches, held until it is known what comes right after the word (#1229): it may go on into a
 * user name or an address ("teh" undone, then "teh7"), and then nothing is learned ([CodeToken]). Known once a space or a
 * mark that ends a token follows the word, by the next key or by the finished text; never known, nothing is learned.
 * Only what outlasts the field waits here: what holds in the field (the journal, the corrections rejected) is done at once.
 * In memory only.
 */
class WordLessons {
    /** A word an undo or a pick is about: [upTo] is the text up to its end, its last [length] characters are the word. */
    class Word(val upTo: String, val length: Int) {
        /** Whether it stands alone; null while not known. */
        internal var alone: Boolean? = null
        /** Already known to be a piece of something longer: nothing will be learned. */
        val isPiece: Boolean get() = alone == false
        internal val held = ArrayList<() -> Unit>()
    }

    private val open = ArrayList<Word>()

    /** The word what is taught now is about ([about]); null: nothing to wait for. */
    var current: Word? = null
        private set

    /** Some word waits to be told what follows it: only then is the editor worth reading for [settle]. */
    val waits: Boolean get() = open.isNotEmpty()

    /**
     * The word of [length] characters ending [before], with [after] following it as far as known; null when it is
     * already known to stand alone, so there is nothing to wait for.
     */
    fun word(before: String, length: Int, after: String = ""): Word? {
        // Kept short: after a key it is looked for in a window of the text before the cursor.
        val word = Word(before.takeLast(length + MAX_ANCHOR), length.coerceAtMost(before.length))
        decide(word, before + after, before.length, ended = false)
        if (word.alone == null) {
            open += word
            if (open.size > MAX_OPEN) open.removeAt(0)
        }
        return word.takeIf { it.alone != true }
    }

    /** Runs [block], whose [teach] calls are about [word]. */
    fun <T> about(word: Word?, block: () -> T): T {
        val outer = current
        current = word
        try {
            return block()
        } finally {
            current = outer
        }
    }

    /** Runs [lesson] about [word]: now when it stands alone (or none is given), later when not known yet, else never. */
    fun teach(word: Word? = current, lesson: () -> Unit) {
        when (word?.alone) {
            null -> if (word == null) lesson() else word.held += lesson
            true -> lesson()
            false -> Unit
        }
    }

    /** The text around the cursor after a key: [before] and [after] it. Words it no longer holds wait for [finish]. */
    fun settle(before: String, after: String) {
        val text = before + after
        for (word in open.toList()) {
            val at = before.lastIndexOf(word.upTo)
            if (at >= 0) decide(word, text, at + word.upTo.length, ended = false)
            if (word.alone != null) close(word)
        }
    }

    /**
     * The field's text as it ended, [text]: every word found in it is decided. [stays]: the text is still in the field, so
     * a word at its end may go on. Unless it [stays], and with no text to read, the words not told are forgotten.
     */
    fun finish(text: String?, stays: Boolean) {
        if (text == null) return clear()
        for (word in open.toList()) {
            val at = text.lastIndexOf(word.upTo)
            if (at >= 0) decide(word, text, at + word.upTo.length, ended = !stays)
            if (word.alone != null) close(word)
        }
        if (!stays) clear()
    }

    /** Another field, or learning went off: what was not told is never learned. */
    fun clear() {
        for (word in open) {
            word.alone = false
            word.held.clear()
        }
        open.clear()
    }

    private fun close(word: Word) {
        open.remove(word)
        if (word.alone == true) word.held.forEach { it() }
        word.held.clear()
    }

    private fun decide(word: Word, text: String, end: Int, ended: Boolean) {
        val range = end - word.length until end
        word.alone = when {
            CodeToken.holds(text, range) -> false
            // Letters went on right after it: it is no longer that word.
            text.getOrNull(end)?.let(AutocorrectSession::isWordChar) == true -> false
            ended || (end until text.length).any { CodeToken.breaks(text[it]) } -> true
            else -> null
        }
    }

    private companion object {
        const val MAX_OPEN = 20
        /** How much of the text before a word is kept to find it again. */
        const val MAX_ANCHOR = 64
    }
}