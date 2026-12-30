package com.github.dm17ryk.smartaikeyboard.engine

import java.text.Normalizer

/**
 * The language a word the user adds or edits by hand belongs to, by its letters (#1086): a Hebrew word in the
 * English list does nothing, English words never meet its letters.
 */
object WordHome {
    /** A language that is on, with the letters ([letters], lower-case code points) its page types. */
    class Language(val id: String, val letters: Set<Int>)

    /**
     * The one of [languages] whose letters [word] is written in; [open], the list the user looks at, when it is one
     * of several. A letter with a mark no language has ("é" with only English on) counts as the letter without it.
     * A word in the letters of two languages ("SMS-ку") stays in [open] when that has some of them, else it goes to
     * the one with most. A word without letters stays in [open]. Null when a letter is in none of [languages].
     */
    fun of(word: String, open: String, languages: List<Language>): String? {
        val letters = Normalizer.normalize(word, Normalizer.Form.NFC).lowercase().codePoints().toArray().filter(Character::isLetter)
        if (letters.isEmpty()) return open
        // Only a letter no language has loses its mark: the others still tell the language ("crème brûlée" is French without "û").
        return among(letters.map { c -> if (languages.any { c in it.letters }) c else withoutMark(c) }, open, languages)
    }

    private fun among(letters: List<Int>, open: String, languages: List<Language>): String? {
        if (letters.any { c -> languages.none { c in it.letters } }) return null
        val whole = languages.filter { it.letters.containsAll(letters) }
        val possible = whole.ifEmpty { languages.filter { l -> letters.any { it in l.letters } } }
        if (possible.any { it.id == open }) return open
        return possible.maxByOrNull { l -> letters.count { it in l.letters } }?.id
    }

    private fun withoutMark(letter: Int): Int =
        Normalizer.normalize(String(Character.toChars(letter)), Normalizer.Form.NFD).codePointAt(0)
}