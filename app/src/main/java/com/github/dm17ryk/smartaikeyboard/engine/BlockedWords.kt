package com.github.dm17ryk.smartaikeyboard.engine

import java.text.Normalizer
import java.util.Locale
import java.util.NavigableSet
import java.util.TreeSet

/**
 * The user's "Never suggest" words (#45), one list for every language. The keyboard never offers one
 * in the suggestion strip, never puts one in on its own (a correction, a completion, a merge, a name's
 * capitals) and never learns one; a word the user types in full stays as typed, since the dictionary
 * still knows it.
 *
 * A word matches whole and in any case ([key]): "Damn", "DAMN" and "damn" are one word, and so are
 * "Блин" and "блин", "ещё" and "еще". The case is folded the same way whatever the phone's language (no
 * Turkish dotless i), letters with accents compare as one however they were composed, Greek's final
 * sigma counts as sigma and the typographic apostrophe as the plain one. Hebrew has no case: its words
 * match as written. Immutable: a change makes a new list.
 *
 * Turkish and Azerbaijani read a capital "I" as "ı", every other language as "i" ([Casing]), so the list holds two kinds
 * of words (#1110). One saved as it was written is read by each language in its own capitals: "Irak" is "irak" in English
 * and "ırak" in Turkish. One saved by an older version is in small letters by the plain rules, and how it was written is
 * lost: in Turkish it also stands for the word with an "ı" at its start.
 */
class BlockedWords private constructor(
    /** The words saved by an older version. */
    private val saved: NavigableSet<String>,
    /** Every word as a language with the plain rules reads it. */
    private val keys: NavigableSet<String>,
    /** Every word as Turkish reads it. */
    private val dotted: NavigableSet<String>,
    val size: Int,
) {
    val isEmpty: Boolean get() = size == 0

    /**
     * What the debug log hides: it knows no language, so the words as any language reads them, and one with "ı" also as
     * its capitals read by the plain rules ("Irak" and "IRAK" for "ırak").
     */
    private val hidden: NavigableSet<String> =
        if (dotted === keys && keys.none { 'ı' in it }) keys
        else TreeSet(keys + dotted).apply {
            filter { 'ı' in it }.forEach { add(it.replace('ı', 'i')); if (it[0] == 'ı') add("i" + it.substring(1)) }
        }

    /**
     * The length of the longest word of the list: a longer text starts none, and only its first so many
     * characters can be one, so a long token (a pasted link) costs no more than a short one, key by key.
     */
    private val maxKeyLen: Int = hidden.maxOfOrNull { it.length } ?: 0

    /** Whether the one word [word] is on the list. */
    operator fun contains(word: String): Boolean = keys.isNotEmpty() && key(word) in keys

    /**
     * Whether [text] holds a word of the list: the text itself, one of its words split at spaces ("в
     * общем" holds "общем"), with or without the punctuation around it ("damn!"), or a word inside one
     * glued by punctuation ("ok,damn"). A word with a hyphen or an apostrophe is one word: "кто-то" is
     * not "то". Run on every suggestion of every key press: one word (the usual suggestion) is one look-up.
     */
    fun hits(text: String): Boolean = hits(text, keys)

    private fun hits(text: String, words: Set<String>): Boolean {
        if (words.isEmpty()) return false
        if (text.all(::isWordChar)) return key(text) in words
        return ranges(text, parts = false, words).any()
    }

    /**
     * [hits] for a text of a language with the capitals of [casing] (#1100, #1110). A word saved by an older version had its
     * capital "I" read as "i", so a Turkish word that starts with "ı" is looked up that way too ("Işık" was saved as "işık").
     */
    fun hits(text: String, casing: Casing): Boolean = !isEmpty && inForms(text, casing) { form, words -> hits(form, words) }

    /** [contains] for a word of a language with the capitals of [casing], as [hits] has it. */
    fun contains(word: String, casing: Casing): Boolean = !isEmpty && inForms(word, casing) { form, words -> key(form) in words }

    private inline fun inForms(text: String, casing: Casing, listed: (String, Set<String>) -> Boolean): Boolean {
        if (!casing.dotted) return listed(text, keys) // [key] knows the codes of the Arabic script (#1291)
        val lower = casing.forPlain(text)
        if (listed(lower, dotted)) return true
        if (saved.isEmpty() || 'ı' !in lower) return false
        val typed = StringBuilder(lower)
        for (i in lower.indices) if (lower[i] == 'ı' && (i == 0 || !isWordChar(lower[i - 1]))) typed.setCharAt(i, 'i')
        return listed(typed.toString(), saved)
    }

    /**
     * Whether [text], the word being typed, is the start of a word of the list ("dam" for "damn"), or
     * the whole word: the debug log hides such a word while it is typed, key by key (#45).
     */
    fun startsWord(text: String): Boolean {
        if (keys.isEmpty()) return false
        val k = key(text)
        if (k.isEmpty() || k.length > maxKeyLen) return false
        return hidden.ceiling(k)?.startsWith(k) == true
    }

    /**
     * Whether [text] begins with a word of the list ("damned" with "damn"), or is one: a completion
     * offered for the word, which the debug log hides along with it (#45).
     */
    fun beginsWithWord(text: String): Boolean {
        if (keys.isEmpty()) return false
        return beginsWithKey(key(text))
    }

    /** Whether the key [k] is a word of the list or begins with one: only its first [maxKeyLen] characters are looked at. */
    private fun beginsWithKey(k: String): Boolean = (1..minOf(k.length, maxKeyLen)).any { k.substring(0, it) in hidden }

    /**
     * [text] with every word of the list in it ([hits]) written as stars, one per character, for the
     * debug log (#45): what was typed keeps its shape and length, never the word. Here a compound is
     * looked at part by part too: "damn-it" and "damn_it" are written "****-it" and "****_it". With
     * [prefixes], also every part that starts a word of the list with two letters or more ("da", "dam"
     * for "damn") or begins with one ("damned"): what may have been typed on the way to one, and the
     * completions offered for it. One letter alone is left: it would hide half of every text.
     */
    fun mask(text: String, prefixes: Boolean = false): String {
        if (keys.isEmpty()) return text
        val found = ranges(text, parts = true, hidden).toList() +
            if (prefixes) PART.findAll(text).filter { tells(it.value) }.map { it.range }.toList() else emptyList()
        if (found.isEmpty()) return text
        val out = StringBuilder(text)
        found.forEach { r -> for (i in r) out.setCharAt(i, MASK) }
        return out.toString()
    }

    /** Whether the one part [part] starts a word of the list with two letters or more, or begins with one. */
    private fun tells(part: String): Boolean {
        val k = key(part)
        if (k.length < MIN_START) return false
        // A part longer than every word of the list starts none of them.
        if (k.length <= maxKeyLen && hidden.ceiling(k)?.startsWith(k) == true) return true
        return beginsWithKey(k)
    }

    /** Where the words of [words] are in [text]; with [parts], also each part of a compound. */
    private fun ranges(text: String, parts: Boolean, words: Set<String>): Sequence<IntRange> = sequence {
        if (key(text) in words) {
            // The text is the word, maybe with punctuation around it ("damn!"): only the word.
            yield(text.indexOfFirst(::isWordChar)..text.indexOfLast(::isWordChar))
            return@sequence
        }
        for (chunk in CHUNK.findAll(text)) {
            val whole = chunk.range
            val start = chunk.value.indexOfFirst(::isWordChar)
            if (start < 0) continue
            val end = chunk.value.indexOfLast(::isWordChar)
            // The chunk without the punctuation around it ("damn!"): [key] drops it too.
            if (key(chunk.value) in words) {
                yield(whole.first + start..whole.first + end)
                continue
            }
            for (word in word().findAll(chunk.value)) {
                if (key(word.value) in words) {
                    yield(whole.first + word.range.first..whole.first + word.range.last)
                } else if (parts) {
                    for (part in PART.findAll(word.value)) {
                        if (key(part.value) in words) {
                            val at = whole.first + word.range.first
                            yield(at + part.range.first..at + part.range.last)
                        }
                    }
                }
            }
        }
    }

    override fun equals(other: Any?): Boolean =
        other is BlockedWords && other.size == size && other.saved == saved && other.keys == keys && other.dotted == dotted

    override fun hashCode(): Int = keys.hashCode()

    override fun toString(): String = "BlockedWords($size words)" // never the words: they may be logged

    /** Why a word cannot go on the list ([problem]). */
    enum class Problem {
        /** Spaces or control characters in it: more than one word. */
        NOT_ONE_WORD,
        /** No letter or digit: only punctuation, or nothing. */
        NO_LETTERS,
        /** Longer than [MAX_WORD_LENGTH]. */
        TOO_LONG,
    }

    companion object {
        val EMPTY = TreeSet<String>().let { BlockedWords(it, it, it, 0) }

        /** The capitals of Turkish and Azerbaijani, the only ones read by other rules than the plain. */
        private val DOTTED = Casing.of("tr")

        /** Longer "words" are not words, as for the learned words. */
        const val MAX_WORD_LENGTH = LearnedWords.MAX_WORD_LENGTH

        private const val MASK = '*'
        /** The shortest start of a word of the list [mask] hides. */
        private const val MIN_START = 2
        private val CHUNK = Regex("""\S+""")
        /**
         * A word inside a chunk: letters, marks and digits, joined by hyphens, apostrophes or the marks of the
         * languages ([WordMarks]: Hebrew "צה״ל", "ג׳ירפה", Catalan "cel·la"), which come and go with the packs.
         */
        private class Word(val marks: String) {
            val regex = Regex("""[\p{L}\p{M}\p{N}]+(?:['’\-־${marks.map { "\\x{" + Integer.toHexString(it.code) + "}" }.joinToString("")}][\p{L}\p{M}\p{N}]+)*""")
        }
        @Volatile private var made = Word(WordMarks.all)
        private fun word(): Regex {
            val marks = WordMarks.all
            return (made.takeIf { it.marks == marks } ?: Word(marks).also { made = it }).regex
        }
        /** A part of a compound, for [mask]: split also at hyphens, apostrophes and underscores. */
        private val PART = Regex("""[\p{L}\p{M}\p{N}]+""")
        /** What [key] drops at either end of a word: anything but a letter, a mark or a digit. */
        private val EDGES = Regex("""^[^\p{L}\p{M}\p{N}]+|[^\p{L}\p{M}\p{N}]+$""")

        /** The list of [saved], words an older version saved in small letters, and [written], those saved as written (#1110). */
        fun of(saved: Iterable<String>, written: Collection<String> = emptyList()): BlockedWords {
            val old = saved.map { key(it) }.filterTo(TreeSet()) { problemWithKey(it) == null }
            val new = written.map(::asWritten).filterTo(LinkedHashSet(), ::isValid)
            return when {
                new.isNotEmpty() ->
                    BlockedWords(old, new.mapTo(TreeSet(old)) { key(it) }, new.mapTo(TreeSet(old)) { key(it, DOTTED) }, old.size + new.size)
                old.isEmpty() -> EMPTY
                else -> BlockedWords(old, old, old, old.size)
            }
        }

        /** [word] as it is saved and shown (#1110): with its capitals, composed, without the punctuation and spaces around it. */
        fun asWritten(word: String): String {
            val composed = if (Normalizer.isNormalized(word, Normalizer.Form.NFC)) word else Normalizer.normalize(word, Normalizer.Form.NFC)
            return if (composed.isNotEmpty() && isWordChar(composed.first()) && isWordChar(composed.last())) composed
            else composed.replace(EDGES, "")
        }

        /** The [key] of [word] read by a language with the capitals of [casing]. */
        fun key(word: String, casing: Casing): String = key(casing.forPlain(word))

        /**
         * The form a word is compared in: composed (NFC), without the punctuation and spaces around it,
         * lower case by the language-free rules (Locale.ROOT; the Turkish "İ" as "i", not as "i" and a dot), "ё" as "е" (as the dictionary compares
         * them), Greek's final sigma as sigma, the typographic apostrophe and the Hebrew geresh as the plain one. In Arabic
         * script without vowel marks, one code for a letter that has several ([ArabicLetters], #1291).
         */
        fun key(word: String): String {
            // The Hebrew geresh (׳) is the apostrophe too: a word blocked either way is blocked both ways (#761).
            val key = asWritten(word).lowercase(Locale.ROOT).replace("i\u0307", "i").replace('ё', 'е').replace('ς', 'σ').replace('’', '\'').replace('׳', '\'')
            return ArabicLetters.ARABIC.fold(key)
        }

        /** Whether [word] can be on the list: one word, at most [MAX_WORD_LENGTH] characters, with a letter or a digit. */
        fun isValid(word: String): Boolean = problem(word) == null

        /** What keeps [word] off the list; null when it can go on it (in its [key] form). */
        fun problem(word: String): Problem? = problemWithKey(key(word))

        private fun problemWithKey(key: String): Problem? = when {
            key.none(Char::isLetterOrDigit) || ArabicLetters.isOnlyMarks(key) -> Problem.NO_LETTERS
            key.any { it.isWhitespace() || it.isISOControl() } -> Problem.NOT_ONE_WORD
            key.length > MAX_WORD_LENGTH -> Problem.TOO_LONG
            else -> null
        }

        /** A letter, a mark (an accent written apart) or a digit. */
        private fun isWordChar(c: Char): Boolean = when (Character.getType(c).toByte()) {
            Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
            else -> c.isLetterOrDigit()
        }
    }
}
