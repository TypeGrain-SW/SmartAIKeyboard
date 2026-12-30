package com.github.dm17ryk.smartaikeyboard.engine

import java.util.Locale

// Compiled into buildSrc as well (see Lexicon.kt): it uses only the Kotlin and Java libraries.

/**
 * The capital and small letters of a language (#1100). Turkish and Azerbaijani have two letters i: "i" has the capital
 * "İ", and "ı" has "I". Every other language goes by the plain rules. The phone's language is never asked.
 *
 * A word is cased in the language it is looked up in, which is not always that of the page on the screen (#980).
 */
class Casing private constructor(private val locale: Locale) {
    private val plain: Boolean get() = locale === Locale.ROOT

    fun lower(word: String): String = word.lowercase(locale)

    /** [lower] where [plainLower], the same by the plain rules, is at hand: nothing new is made where those are right. */
    fun lower(word: String, plainLower: String): String = if (plain) plainLower else lower(word)

    fun upper(word: String): String = word.uppercase(locale)

    fun lower(letter: Char): Char = if (letter == 'I' && !plain) 'ı' else letter.lowercaseChar()

    fun upper(letter: Char): Char = if (letter == 'i' && !plain) 'İ' else letter.uppercaseChar()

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

        /** The casing of the language [lang], an id as the packs have it ("tr", "pt-BR"). */
        fun of(lang: String): Casing = when (lang.substringBefore('-')) {
            "tr", "az" -> DOTTED
            else -> PLAIN
        }
    }
}
