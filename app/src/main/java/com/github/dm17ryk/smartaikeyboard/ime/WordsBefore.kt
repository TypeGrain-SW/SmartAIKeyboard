package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.WordLanguage

/** The words before the one being typed in a message of several languages (#978), read from the text before it. */
internal object WordsBefore {
    private val LETTERS = Regex("\\p{L}+")

    /** The words at the end of [text], the nearest first, whatever stands between them: what the message is written in. */
    fun all(text: String, atFieldStart: Boolean): List<String> {
        val words = LETTERS.findAll(text).map { it.value }.toList()
        // The first may be cut off.
        val whole = if (!atFieldStart && text.firstOrNull()?.isLetter() == true) words.drop(1) else words
        return whole.takeLast(MOST).asReversed()
    }

    /** How many words back are read. */
    private const val MOST = 6

    /** The words of the sentence at the end of [text], the nearest first, as [AutocorrectSession.previousWordOf] reads each. */
    fun of(text: String, atFieldStart: Boolean): List<String> {
        val words = ArrayList<String>(MOST)
        var rest = text
        while (words.size < MOST) {
            val word = AutocorrectSession.previousWordOf(rest, atFieldStart) ?: break
            if (word == BigramModel.START) break
            words += word
            rest = rest.trimEnd(' ').dropLast(word.length)
            // A piece of a longer token ("Wi-Fi", "x2go") is the last word read.
            if (rest.isNotEmpty() && rest.last() != ' ') break
        }
        return words
    }

    /**
     * The last of [words] in the language of the page, for the context of the next word of it, when the word right
     * before is in another language; null when that word is the context, as always.
     */
    fun said(words: List<String>, languages: WordLanguage): String? {
        val langs = languages.ofAll(words)
        if (langs.isEmpty() || langs[0] == null || langs[0] == languages.page) return null
        return langs.indexOf(languages.page).takeIf { it >= 0 }?.let(words::get)
    }
}