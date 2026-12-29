package com.github.dm17ryk.smartaikeyboard.engine

import java.util.Locale

/**
 * A word typed on the wrong letters (#908): "ghbdtn" with the English page on the screen, where the same keys
 * of the Russian page spell "привет". [offer] finds it for the suggestion strip, which only offers it: Space
 * keeps doing what it did.
 *
 * Offered when the typed letters are nothing in the language on the screen: no word, name, learned word or
 * short form, not the start of a word, not written like code ("getUser"). In the other language they must spell
 * a word its list has, common enough for its length, since a short run of letters spells something in many
 * languages; more common yet when the corrector has a correction for the letters, as then they may be a typo.
 */
object WrongLetters {

    /** Another language that is on: where its letters are and its words. */
    class Page(val lang: String, val places: LetterPlaces, val lexicon: Lexicon, val rude: RudeWords = RudeWords.EMPTY)

    /** [text] is what was meant, written with the capitals typed, in the language [lang]. */
    data class Offer(val lang: String, val text: String)

    /**
     * The word [typed] was meant to be in one of the languages [others], the commonest there; null when there
     * is none. [here] is where the letters of the page on the screen are, [corrector] and [result] its
     * corrector and what that says of [typed].
     */
    fun offer(typed: String, here: LetterPlaces, others: List<Page>, corrector: Corrector, result: Corrector.Result): Offer? {
        val lower = typed.lowercase(Locale.ROOT)
        if (typed.length < MIN_LENGTH || writtenLikeCode(typed) || !typed.all(Char::isLetter)) return null
        val limits = if (result.autoCorrection == null) RANK_LIMITS else RANK_LIMITS_IF_CORRECTED
        val limit = limits[minOf(typed.length, limits.lastIndex)]
        val found = others.mapNotNull { page -> word(lower, here, page, limit, corrector)?.let { page to it } }
            .minByOrNull { (page, word) -> page.lexicon.idOf(word) } ?: return null
        if (meansSomething(typed, lower, corrector, result)) return null
        return Offer(found.first.lang, withCapitals(typed, found.second))
    }

    private fun word(lower: String, here: LetterPlaces, page: Page, limit: Int, corrector: Corrector): String? {
        val word = here.retype(lower, page.places) ?: return null
        val rank = page.lexicon.rank(word) ?: return null
        if (rank >= limit || corrector.blocked.hits(word)) return null
        return word.takeIf { corrector.offerRude || it !in page.rude }
    }

    /** Whether [typed] is something in the language on the screen, or on the way to it. */
    internal fun meansSomething(typed: String, lower: String, corrector: Corrector, result: Corrector.Result): Boolean =
        result.typedIsKnown || corrector.isKnown(typed) || corrector.spellsAbbreviation(typed) ||
            result.suggestions.any { it.text.lowercase(Locale.ROOT).startsWith(lower) }

    /** A capital after a small letter, or capitals and then small letters: a name in a program, not a word. */
    private fun writtenLikeCode(typed: String): Boolean =
        typed.drop(1).any(Char::isUpperCase) && !typed.all { it.isUpperCase() || !it.isLowerCase() }

    private fun withCapitals(typed: String, word: String): String = when {
        !typed[0].isUpperCase() -> word
        typed.length > 1 && typed.all(Char::isUpperCase) -> word.uppercase(Locale.ROOT)
        else -> word.replaceFirstChar { it.titlecase(Locale.ROOT) }
    }

    private const val MIN_LENGTH = 3

    /**
     * By the number of letters, the last for longer words: the word's rank in its list must be below this.
     * Chosen on typos and on words of the held-out sentences typed on the other pages (#908): of 4000 typos a
     * language some 10 get an offer.
     */
    private val RANK_LIMITS = intArrayOf(0, 0, 0, 3_000, 30_000, 100_000, Int.MAX_VALUE)
    private val RANK_LIMITS_IF_CORRECTED = intArrayOf(0, 0, 0, 300, 1_000, 30_000, 100_000)
}
