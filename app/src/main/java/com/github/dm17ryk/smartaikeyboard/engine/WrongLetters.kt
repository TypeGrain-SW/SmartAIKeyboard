package com.github.dm17ryk.smartaikeyboard.engine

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

    /**
     * Another language that is on: where its letters are and its words. [touched]: its page as the phone draws it,
     * null when that is not known; [learned]: the words its user taught the keyboard.
     */
    class Page(
        val lang: String, val places: LetterPlaces, val lexicon: Lexicon, val rude: RudeWords = RudeWords.EMPTY,
        val touched: TouchedPage? = null, val learned: LearnedWords? = null,
    ) {
        internal val casing = Casing.of(lang)

        internal fun has(word: String): Boolean = lexicon.contains(word) || learned?.get(word) != null
    }

    /** [text] is what was meant, written with the capitals typed, in the language [lang]. */
    data class Offer(val lang: String, val text: String)

    /**
     * The word [typed] was meant to be in one of the languages [others]; null when there is none. [here] is where
     * the letters of the page on the screen are, [corrector] and [result] its corrector and what that says of [typed].
     *
     * Two guesses, for two kinds of finger (#982). One that goes by the phone's own places: the [touches] of the
     * letters on the page [drawn] on the screen, read against the other page as the phone draws it. If they spell
     * nothing there, one that goes by the places of a computer keyboard ([LetterPlaces]).
     *
     * A language with mostly the letters on the screen is not guessed at: a typo of the one is often near a word of the
     * other, and nobody measured how often. Its words are only left alone.
     */
    fun offer(
        typed: String, here: LetterPlaces, others: List<Page>, corrector: Corrector, result: Corrector.Result,
        touches: List<Touch?> = emptyList(), drawn: TouchedPage? = null,
    ): Offer? {
        val lower = corrector.casing.lower(typed)
        if (typed.length < MIN_LENGTH || writtenLikeCode(typed)) return null
        // Right in a language that is on, with the same letters: left alone.
        if (others.any { it.has(if (it.casing === corrector.casing) lower else it.casing.lower(typed)) }) return null
        val pages = others.filterNot { it.places.hasLettersOf(here) }
        val corrected = result.autoCorrection != null
        val found = (if (drawn != null) byTouch(lower, touches, drawn, pages, corrected, corrector) else null)
            ?: byPlace(lower, here, pages, corrected, corrector) ?: return null
        if (meansSomething(typed, lower, corrector, result)) return null
        return Offer(found.lang, withCapitals(typed, found.text, Casing.of(found.lang)))
    }

    private fun byTouch(
        lower: String, touches: List<Touch?>, drawn: TouchedPage, others: List<Page>, corrected: Boolean, corrector: Corrector,
    ): Offer? {
        val limit = limit(TOUCH_RANK_LIMITS, TOUCH_RANK_LIMITS_IF_CORRECTED, lower, corrected)
        val (page, found) = others.flatMap { page ->
            if (page.touched == null) emptyList()
            else TouchedPage.read(lower, touches, drawn, page.touched, page.lexicon, TOUCH_SLACK, page.learned?.list()?.map { it.word }.orEmpty())
                .filter { (it.learned || it.id < limit) && allowed(it.word, page, corrector) }.map { page to it }
        }.minByOrNull { (_, found) -> found.cost + found.surprise } ?: return null
        return Offer(page.lang, found.word)
    }

    /** The commonest word the places of a computer keyboard give. */
    private fun byPlace(lower: String, here: LetterPlaces, others: List<Page>, corrected: Boolean, corrector: Corrector): Offer? {
        if (!lower.all(Char::isLetter)) return null
        val limit = limit(RANK_LIMITS, RANK_LIMITS_IF_CORRECTED, lower, corrected)
        return others.mapNotNull { page ->
            val word = here.retype(lower, page.places) ?: return@mapNotNull null
            val rank = if (page.learned?.get(word) != null) 0 else page.lexicon.rank(word)?.takeIf { it < limit } ?: return@mapNotNull null
            if (allowed(word, page, corrector)) rank to Offer(page.lang, word) else null
        }.minByOrNull { (rank, _) -> rank }?.second
    }

    private fun allowed(word: String, page: Page, corrector: Corrector): Boolean =
        !corrector.blocked.hits(word, Casing.of(page.lang)) && (corrector.offerRude || word !in page.rude)

    private fun limit(plain: IntArray, ifCorrected: IntArray, typed: String, corrected: Boolean): Int =
        (if (corrected) ifCorrected else plain).let { it[minOf(typed.length, it.lastIndex)] }

    /** Whether [typed] is something in the language on the screen, or on the way to it. */
    internal fun meansSomething(typed: String, lower: String, corrector: Corrector, result: Corrector.Result): Boolean =
        result.typedIsKnown || corrector.isKnown(typed) || corrector.spellsAbbreviation(typed) ||
            result.suggestions.any { corrector.casing.lower(it.text).startsWith(lower) }

    /** A capital after a small letter, or capitals and then small letters: a name in a program, not a word. */
    private fun writtenLikeCode(typed: String): Boolean =
        typed.drop(1).any(Char::isUpperCase) && !typed.all { it.isUpperCase() || !it.isLowerCase() }

    private fun withCapitals(typed: String, word: String, casing: Casing): String = when {
        !typed[0].isUpperCase() -> word
        typed.length > 1 && typed.all(Char::isUpperCase) -> casing.upper(word)
        else -> word.replaceFirstChar(casing::title)
    }

    private const val MIN_LENGTH = 3

    /**
     * By the number of letters, the last for longer words: the word's rank in its list must be below this.
     * Chosen on typos and on words of the held-out sentences typed on the other pages (#908): of 4000 typos a
     * language some 10 get an offer.
     */
    internal val RANK_LIMITS = intArrayOf(0, 0, 0, 3_000, 30_000, 100_000, Int.MAX_VALUE)
    internal val RANK_LIMITS_IF_CORRECTED = intArrayOf(0, 0, 0, 300, 1_000, 30_000, 100_000)

    /**
     * The same for the touches, which leave room for slips and so fit more words: how far off they may be together
     * ([TouchedPage]), and stricter ranks. Chosen on the tuning set of the mixed messages (WordsByPlaceEvalTest, #982).
     */
    internal const val TOUCH_SLACK = 2.0
    private val TOUCH_RANK_LIMITS = intArrayOf(0, 0, 0, 900, 9_000, 30_000, Int.MAX_VALUE)
    private val TOUCH_RANK_LIMITS_IF_CORRECTED = intArrayOf(0, 0, 0, 90, 300, 9_000, 30_000)
}
