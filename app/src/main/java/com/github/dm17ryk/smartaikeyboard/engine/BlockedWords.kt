package com.github.dm17ryk.smartaikeyboard.engine

import java.text.Normalizer
import java.util.Locale

/**
 * The user's "Never suggest" words (#45), one list for every language. The keyboard never offers one
 * in the suggestion strip, never puts one in on its own (a correction, a completion, a merge, a name's
 * capitals) and never learns one; a word the user types in full stays as typed, since the dictionary
 * still knows it.
 *
 * A word matches whole and in any case ([key]): "Damn", "DAMN" and "damn" are one word, and so are
 * "Блин" and "блин". The case is folded the same way whatever the phone's language (no Turkish dotless
 * i), letters with accents compare as one however they were composed, and Greek's final sigma counts
 * as sigma. Hebrew has no case: its words match as written. Immutable: a change makes a new list.
 */
class BlockedWords private constructor(private val keys: Set<String>) {

    val isEmpty: Boolean get() = keys.isEmpty()

    val size: Int get() = keys.size

    /** Whether the one word [word] is on the list. */
    operator fun contains(word: String): Boolean = keys.isNotEmpty() && key(word) in keys

    /**
     * Whether [text] holds a word of the list: the text itself, one of its words split at spaces ("в
     * общем" holds "общем"), with or without the punctuation around it ("damn!"), or a word inside one
     * glued by punctuation ("ok,damn"). A word with a hyphen or an apostrophe is one word: "кто-то" is
     * not "то".
     */
    fun hits(text: String): Boolean = keys.isNotEmpty() && ranges(text).any()

    /**
     * [text] with every word of the list in it ([hits]) written as stars, one per character, for the
     * debug log (#45): what was typed keeps its shape and length, never the word.
     */
    fun mask(text: String): String {
        if (keys.isEmpty()) return text
        val found = ranges(text).toList()
        if (found.isEmpty()) return text
        val out = StringBuilder(text)
        found.forEach { r -> for (i in r) out.setCharAt(i, MASK) }
        return out.toString()
    }

    /** Where the words of the list are in [text]. */
    private fun ranges(text: String): Sequence<IntRange> = sequence {
        if (key(text) in keys) {
            yield(text.indices)
            return@sequence
        }
        for (chunk in CHUNK.findAll(text)) {
            val whole = chunk.range
            if (key(chunk.value) in keys) {
                yield(whole)
                continue
            }
            val start = chunk.value.indexOfFirst(Char::isLetterOrDigit)
            if (start < 0) continue
            val end = chunk.value.indexOfLast(Char::isLetterOrDigit)
            if (key(chunk.value.substring(start, end + 1)) in keys) {
                yield(whole.first + start..whole.first + end)
                continue
            }
            for (word in WORD.findAll(chunk.value)) {
                if (key(word.value) in keys) yield(whole.first + word.range.first..whole.first + word.range.last)
            }
        }
    }

    override fun equals(other: Any?): Boolean = other is BlockedWords && other.keys == keys

    override fun hashCode(): Int = keys.hashCode()

    override fun toString(): String = "BlockedWords(${keys.size} words)" // never the words: they may be logged

    companion object {
        val EMPTY = BlockedWords(emptySet())

        /** Longer "words" are not words, as for the learned words. */
        const val MAX_WORD_LENGTH = LearnedWords.MAX_WORD_LENGTH

        private const val MASK = '*'
        private val CHUNK = Regex("""\S+""")
        /** A word inside a chunk: letters, marks and digits, joined by hyphens or apostrophes. */
        private val WORD = Regex("""[\p{L}\p{M}\p{N}]+(?:['’\-־][\p{L}\p{M}\p{N}]+)*""")

        fun of(words: Iterable<String>): BlockedWords {
            val keys = words.map(::key).filterTo(HashSet(), ::isValidKey)
            return if (keys.isEmpty()) EMPTY else BlockedWords(keys)
        }

        /**
         * The form a word is compared in: composed (NFC), trimmed, lower case by the language-free
         * rules (Locale.ROOT), Greek's final sigma as sigma.
         */
        fun key(word: String): String =
            Normalizer.normalize(word.trim(), Normalizer.Form.NFC).lowercase(Locale.ROOT).replace('ς', 'σ')

        /**
         * Whether [word] can be on the list: one word, at most [MAX_WORD_LENGTH] characters, with a
         * letter or a digit, no spaces or control characters.
         */
        fun isValid(word: String): Boolean = isValidKey(key(word))

        private fun isValidKey(key: String): Boolean =
            key.isNotEmpty() && key.length <= MAX_WORD_LENGTH && key.any(Char::isLetterOrDigit) &&
                key.none { it.isWhitespace() || it.isISOControl() }
    }
}
