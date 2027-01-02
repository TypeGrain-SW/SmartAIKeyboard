package com.github.dm17ryk.smartaikeyboard.engine

import java.io.BufferedReader

/**
 * Common phrases of one language, offered whole while their first words are typed (#140):
 * "доб" offers "доброе утро", "как д" offers "дела?", "good m" offers "morning".
 *
 * Read from assets/phrases/<lang>.txt: one phrase per line, most common first, "#" starts a comment.
 * Phrases are written as they look in the middle of a sentence ("как дела?", "how are you?", "I miss you");
 * a capital typed at the start of the word carries over to what is offered. The phrases the user
 * typed often ([PersonalModel.learnedPhrases]) are a list of this kind too.
 */
class Phrases(lines: List<String>, /** That of the phrases' language. */ private val casing: Casing = Casing.PLAIN) {

    private val phrases: List<List<String>> =
        lines.map { line -> line.split(' ').filter { it.isNotEmpty() } }.filter { it.size >= 2 }

    /** Each phrase's words as compared ([bare]), worked out once: a key press only compares them. */
    private val bareWords: List<List<String>> = phrases.map { phrase -> phrase.map { bare(it, casing) } }

    val size: Int get() = phrases.size

    /**
     * What a tap should put in place of [typed], the word being typed, to finish a phrase; null when
     * no phrase fits. [before] are the words typed before it in this sentence, oldest first (see
     * [wordsBefore]). A phrase that matches more of those words wins over one that matches fewer,
     * then the order of the list decides. A phrase is offered from its first word only once
     * [MIN_FIRST] letters are typed, so "i" or "no" alone does not bring up a phrase.
     */
    fun complete(before: List<String>, typed: String): String? = complete(listOf(this), before, typed, casing)

    /**
     * The phrase of this list that matches exactly the [k] words before ([typedWords], as compared) and
     * starts its next word with [lower], the word [typed] as compared; null when none does.
     */
    private fun completeAt(k: Int, typedWords: List<String>, lower: String, typed: String): String? {
        for (i in phrases.indices) {
            val words = bareWords[i]
            if (words.size <= k || !words[k].startsWith(lower)) continue
            if ((0 until k).any { j -> typedWords[j] != words[j] }) continue
            val rest = phrases[i].drop(k).joinToString(" ")
            if (fold(rest, casing) == lower) continue // nothing to add
            return if (typed[0].isUpperCase()) rest.replaceFirstChar(casing::upper) else rest
        }
        return null
    }

    companion object {
        val EMPTY = Phrases(emptyList())

        /** Letters of a phrase's first word to type before the phrase is offered. */
        const val MIN_FIRST = 3

        /** The most words before the one being typed that a phrase can match: phrases have at most five words. */
        const val MAX_BEFORE = 4

        /** The most words of a phrase: [MAX_BEFORE] typed, and the one being typed. */
        const val MAX_WORDS = MAX_BEFORE + 1

        /** Characters to read before the word being typed: enough for [MAX_BEFORE] words. */
        const val CONTEXT_CHARS = 64

        /** Punctuation that ends a word of a phrase ("дела?", "привет,"); it is not typed as part of the word. */
        private const val TRAILING = "?!.,؟۔،"

        /** A sentence ends here: the words before it do not belong to the phrase being typed. */
        private const val SENTENCE_END = ".!?؟۔\n"

        /**
         * [complete] over several [lists] at once, as if they were one list in this order: a phrase that
         * matches more of the words before wins whatever list it is in, then the first list's phrases come
         * first. Used for the user's own phrases before the shipped list. All [lists] are of one language, with its [casing].
         */
        fun complete(lists: List<Phrases>, before: List<String>, typed: String, casing: Casing = Casing.PLAIN): String? {
            if (typed.isEmpty() || ArabicLetters.isOnlyMarks(typed)) return null
            val lower = fold(typed, casing)
            for (k in minOf(before.size, MAX_BEFORE) downTo 0) {
                if (k == 0 && typed.length < MIN_FIRST) return null
                val typedWords = before.takeLast(k).map { fold(it, casing) }
                for (list in lists) list.completeAt(k, typedWords, lower, typed)?.let { return it }
            }
            return null
        }

        /** A word as compared: lowercase, "ё" as "е" (often typed without the dots), one kind of apostrophe. */
        private fun fold(word: String, casing: Casing) = casing.lower(word).replace('ё', 'е').replace('’', '\'').replace('׳', '\'')

        /** A phrase's word as compared, without the punctuation that ends it. */
        private fun bare(word: String, casing: Casing) = fold(word, casing).trimEnd { it in TRAILING }

        /**
         * The words of the current sentence in [text], the text right before the word being typed,
         * oldest first and at most [MAX_BEFORE]. Only the words after the last comma or other mark are
         * kept, since a phrase does not run across one. [cutOff]: [text] may begin in the middle of a
         * word, so its first word is dropped. Null when the word being typed continues letters already
         * in the text ("any|thing"): it is not the start of a word.
         */
        fun wordsBefore(text: String, cutOff: Boolean): List<String>? {
            if (text.lastOrNull()?.isLetter() == true) return null
            val end = text.indexOfLast { it in SENTENCE_END }
            val sentence = text.substring(end + 1)
            if (sentence.isNotEmpty() && !sentence.last().isWhitespace()) return emptyList()
            var words = sentence.split(' ', '\t').filter { it.isNotEmpty() }
            if (cutOff && end < 0) words = words.drop(1)
            return words.takeLastWhile { w -> w.all(::inWord) }.takeLast(MAX_BEFORE)
        }

        /** Characters inside a word besides letters and the marks of the languages ([WordMarks]): apostrophes ("don't") and hyphens. */
        private const val WORD_INNER = "'’-"

        private fun inWord(c: Char): Boolean = c.isLetter() || c in WORD_INNER || c in WordMarks || ArabicLetters.isVowelMark(c)

        /** [word] can be one word of a phrase: letters, and the marks inside words ([inWord]). */
        fun isWord(word: String): Boolean = word.any { it.isLetter() } && word.all(::inWord) && !ArabicLetters.isOnlyMarks(word)

        fun load(reader: BufferedReader, casing: Casing = Casing.PLAIN): Phrases = Phrases(
            reader.lineSequence().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }.toList(),
            casing,
        )
    }
}
