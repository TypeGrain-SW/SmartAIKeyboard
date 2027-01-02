package com.github.dm17ryk.smartaikeyboard.engine

import java.util.Locale

// Compiled into buildSrc as well (see Lexicon.kt): it uses only the Kotlin and Java libraries.

/**
 * The capital and small letters of a language (#1100). Turkish and Azerbaijani have two letters i: "i" has the capital
 * "İ", and "ı" has "I". Every other language goes by the plain rules. The phone's language is never asked.
 *
 * A word is cased in the language it is looked up in, which is not always that of the page on the screen (#980).
 */
class Casing private constructor(private val locale: Locale, private val arabic: ArabicLetters? = null) {
    private val plain: Boolean get() = locale === Locale.ROOT && arabic == null

    /**
     * What [word] is looked up and compared by: in small letters, and in Arabic script, which has none, as its language's
     * own keys write it, without vowel marks (#1291). Never for a text that goes into the field: that is [small].
     */
    fun lower(word: String): String = word.lowercase(locale).let { arabic?.fold(it) ?: it }

    /** Whether i and ı are two letters here. */
    val dotted: Boolean get() = locale !== Locale.ROOT

    /** [lower] where [plainLower], the same by the plain rules, is at hand: nothing new is made where those are right. */
    fun lower(word: String, plainLower: String): String = if (plain) plainLower else lower(word)

    /** [text] in small letters and nothing else changed, for a text the user gets to see: every mark and letter code stays. */
    fun small(text: String): String = text.lowercase(locale)

    /** The small letter of [letter], for a text as [small]. */
    fun small(letter: Char): Char = if (letter == 'I' && dotted) 'ı' else letter.lowercaseChar()

    fun upper(word: String): String = word.uppercase(locale)

    /** [lower] of one letter. */
    fun lower(letter: Char): Char = small(letter).let { arabic?.own(it) ?: it }

    fun upper(letter: Char): Char = if (letter == 'i' && dotted) 'İ' else letter.uppercaseChar()

    /** The capital of a word's first letter: "Ss" for "ß". */
    fun title(letter: Char): String = letter.titlecase(locale)

    /** Whether [a] and [b] are one word but for their capitals; "sık" and "sik" are two in Turkish. */
    fun same(a: String, b: String): Boolean = if (plain) a.equals(b, ignoreCase = true) else lower(a) == lower(b)

    /**
     * [word] for a list that compares by the plain rules ([BlockedWords], [RudeWords]): in small letters where those
     * rules would read its capital as another letter, else as it is.
     */
    fun forPlain(word: String): String = if (plain) word else lower(word)

    companion object {
        val PLAIN = Casing(Locale.ROOT)
        private val DOTTED = Casing(Locale.forLanguageTag("tr"))
        private val ARABIC = Casing(Locale.ROOT, ArabicLetters.ARABIC)
        private val PERSIAN = Casing(Locale.ROOT, ArabicLetters.PERSIAN)
        private val URDU = Casing(Locale.ROOT, ArabicLetters.URDU)

        /** The casing of the language [lang], an id as the packs have it ("tr", "pt-BR"). */
        fun of(lang: String): Casing = when (lang.substringBefore('-')) {
            "tr", "az" -> DOTTED
            "ar" -> ARABIC
            "fa" -> PERSIAN
            "ur" -> URDU
            else -> PLAIN
        }
    }
}

/**
 * What makes two writings in Arabic script one word (#1291): the vowel marks and tatweel, the stroke that only draws a word
 * longer, do not count, and yeh, kaf and heh have a code of their own in each language, though they look alike
 * (Arabic ي ك ه, Persian ی ک ه, Urdu ی ک ہ). The codes of the other languages become those of [own]. Letters that differ to
 * the eye stay as they are: alef maqsura in Arabic, the two-eyed heh of Urdu, alef with and without hamza.
 */
class ArabicLetters private constructor(private val yeh: Char, private val kaf: Char, private val heh: Char) {

    /** [c] in the code this language's keys write; any other character as it is. */
    fun own(c: Char): Char = when (c) {
        'ي', 'ی' -> yeh
        'ك', 'ک' -> kaf
        'ه', 'ہ' -> heh
        else -> c
    }

    /**
     * [word] without its vowel marks and tatweel, in this language's codes; the same object when nothing changes. Marks alone
     * ([isOnlyMarks]) stay as they are: a key is never empty, since an empty one is the start of every word.
     */
    fun fold(word: String): String {
        if (word.none { isOptional(it) || own(it) != it } || isOnlyMarks(word)) return word
        return buildString(word.length) { for (c in word) if (!isOptional(c)) append(own(c)) }
    }

    companion object {
        const val TATWEEL = '\u0640'
        private const val SUPERSCRIPT_ALEF = '\u0670'

        val ARABIC = ArabicLetters('ي', 'ك', 'ه')
        val PERSIAN = ArabicLetters('ی', 'ک', 'ه')
        val URDU = ArabicLetters('ی', 'ک', 'ہ')

        /** A vowel mark, which most texts leave out: tanwin, fatha, damma, kasra, shadda, sukun and the small alef. */
        fun isVowelMark(c: Char): Boolean = c in '\u064B'..'\u0652' || c == SUPERSCRIPT_ALEF

        /** What a word may have or lack and still be the same word. */
        private fun isOptional(c: Char): Boolean = isVowelMark(c) || c == TATWEEL

        /**
         * Whether [word] is tatweel and vowel marks with no letter: a tatweel alone is written as a dash ("القاهرة ـ مصر").
         * That is no word: never corrected, joined, learned or counted.
         */
        fun isOnlyMarks(word: String): Boolean = word.isNotEmpty() && word.all(::isOptional)
    }
}
