package com.github.dm17ryk.smartaikeyboard.ime

/**
 * What an undo or a pick teaches, held until the word is left for good (#1229): it may still go on into a user name or a
 * site name ("teh" undone, then "teh7"; "zorbex " picked, then ".com"), and then nothing is learned ([CodeToken]).
 * Nothing is decided at the undo or the pick itself, and a word is always judged by the text around its own place:
 * - after a key, once the space or mark that ends it is typed ([settle]); the space the keyboard adds after a pick may
 *   still go for a period, so that one waits for the key after it ([Word.spaceMayGo]);
 * - as the cursor moves away ([left]), and from the finished text ([finish]).
 * Never found again, nothing is learned. Only what outlasts the field waits here: what holds in the field (the journal,
 * the corrections rejected) is done at once. In memory only.
 */
class WordLessons {
    /** A word an undo or a pick is about: [upTo] is the text up to its end, its last [length] characters are the word. */
    class Word(val upTo: String, val length: Int) {
        /** Whether it stands alone; null while not known. */
        internal var alone: Boolean? = null
        /** Already known to be a piece of something longer: nothing will be learned. */
        val isPiece: Boolean get() = alone == false
        /** The keyboard added the space after it, and takes it back before punctuation. */
        internal var spaceMayGo = false
        internal val held = ArrayList<() -> Unit>()

        // It says where a word is to be looked for, not which word was committed: two commits of one word stay equal.
        override fun equals(other: Any?): Boolean = other is Word
        override fun hashCode(): Int = 0
    }

    private val open = ArrayList<Word>()

    /** The word what is taught now is about ([about]); null: nothing to wait for. */
    var current: Word? = null
        private set

    /** Some word waits: only then is the editor worth reading for [settle] and [left]. */
    val waits: Boolean get() = open.isNotEmpty()

    /** The word of [length] characters ending [before]. */
    fun word(before: String, length: Int): Word {
        // Kept short: it is looked for in a window of the text around the cursor.
        val word = Word(before.takeLast(length + MAX_ANCHOR), length.coerceAtMost(before.length))
        // Glued to a name by what stands before it, it is a piece whatever follows.
        if (CodeToken.holds(before, before.length - word.length until before.length)) {
            word.alone = false
        } else {
            open += word
            if (open.size > MAX_OPEN) open.removeAt(0)
        }
        return word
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

    /** After a key: [before] the cursor. What stood after the cursor all along says nothing of what is typed next. */
    fun settle(before: String) = decideAll(before, ended = false, typing = true)

    /** The cursor moved away: [text] around it; [ended] when it reaches the end of the field. */
    fun left(text: String, ended: Boolean) = decideAll(text, ended, typing = false)

    /**
     * The field's text as it ended, [text]: every word found in it is decided. [stays]: the text is still in the field, so
     * a word at its end may go on. Unless it [stays], and with no text to read, the words not told are forgotten.
     */
    fun finish(text: String?, stays: Boolean) {
        if (text == null) return clear()
        decideAll(text, ended = !stays, typing = stays)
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

    private fun decideAll(text: String, ended: Boolean, typing: Boolean) {
        for (word in open.toList()) {
            val at = text.lastIndexOf(word.upTo)
            if (at < 0) continue
            val end = at + word.upTo.length
            if (typing && word.spaceMayGo && text.length == end + 1 && text[end] == ' ') continue
            val alone = decide(text, end, word.length, ended) ?: continue
            word.alone = alone
            open.removeAll { it === word }
            if (alone) word.held.forEach { it() }
            word.held.clear()
        }
    }

    private fun decide(text: String, end: Int, length: Int, ended: Boolean): Boolean? = when {
        CodeToken.holds(text, end - length until end) -> false
        // Letters went on right after it: it is no longer that word.
        text.getOrNull(end)?.let(AutocorrectSession::isWordChar) == true -> false
        ended -> true
        else -> true.takeIf { (end until text.length).any { CodeToken.breaks(text[it]) } }
    }

    private companion object {
        const val MAX_OPEN = 20
        /** How much of the text before a word is kept to find it again. */
        const val MAX_ANCHOR = 64
    }
}