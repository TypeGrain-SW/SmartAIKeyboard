package com.github.dm17ryk.smartaikeyboard.engine

import java.util.Locale

/**
 * The language of each word of a message in several languages (#978): of the page on the screen and of the
 * other languages that are on. A word's letters tell it first, then which word lists have the word, then the
 * words before it. Nothing here asks for a file: a language whose list is not at hand takes part by its letters only.
 *
 * [here]: the page the word is typed on; [hereLogProb]: how common a word is in its language, null for no word of it.
 */
class WordLanguage(private val here: Page, private val others: List<Page>, private val hereLogProb: (String) -> Double?) {

    /**
     * A language's letters, and its words when its list is at hand. [touched]: its page as the phone draws it, when known.
     * [holds]: the user's own lists of that language say something of a word: learned there, or deleted there (#979).
     * [taught]: only the first of the two.
     */
    class Page(
        val lang: String, val places: LetterPlaces, val touched: TouchedPage? = null, val lexicon: Lexicon? = null,
        val holds: (String) -> Boolean = { false }, val taught: (String) -> Boolean = { false },
    ) {
        internal val casing = Casing.of(lang)

        fun knows(word: String): Boolean = lexicon?.contains(word) == true || holds(word)
    }

    private val pages = listOf(here) + others

    /** The language of the page on the screen. */
    val page: String get() = here.lang

    /** The language of [word], typed after a word in the language [before]; null when it has no letters of any page. */
    fun of(word: String, before: String? = null): String? {
        val plain = word.lowercase(Locale.ROOT)
        val letters = pages.map { p -> p to p.casing.lower(word, plain).count(p.places::has) }
        val most = letters.maxOf { it.second }
        if (most == 0) return null
        val same = letters.filter { it.second == most }.map { it.first }
        if (same.size == 1) return same[0].lang
        val known = same.filter { p -> val lower = p.casing.lower(word, plain); p.knows(lower) || p === here && hereLogProb(lower) != null }
        val possible = known.ifEmpty { same }
        return (possible.firstOrNull { it.lang == before } ?: possible.first()).lang
    }

    /**
     * The language with the letters of this page that the user taught [word] to, when it is no word of this one (#979):
     * it is a word there, so it is not put right here.
     */
    fun taughtIn(word: String): String? {
        val plain = word.lowercase(Locale.ROOT)
        if (others.none { it.taught(it.casing.lower(word, plain)) } || hereLogProb(here.casing.lower(word, plain)) != null) return null
        return others.firstOrNull { it.taught(it.casing.lower(word, plain)) && it.places.hasLettersOf(here.places) }?.lang
    }

    /** The languages of [words], the nearest first, each read after the one before it in the text. */
    fun ofAll(words: List<String>): List<String?> {
        val out = arrayOfNulls<String>(words.size)
        for (i in words.indices.reversed()) out[i] = of(words[i], out.getOrNull(i + 1))
        return out.asList()
    }

    /**
     * The other language [typed] was meant in when the page was not changed back in time: its keys, or the places of
     * its [touches], spell a common word there, and of the words before ([before], their languages) at least as many are
     * of that language as of the page's own: a message goes on in its language. A word of the page's own language must be
     * far less common than that. Null when it is a word, or a slip, of this page.
     */
    fun meantIn(typed: String, touches: List<Touch?>, before: List<String?>): String? {
        val lower = here.casing.lower(typed)
        if (lower.isEmpty() || !lower.all(Char::isLetter)) return null
        val limit = RANK_LIMITS[minOf(lower.length, RANK_LIMITS.lastIndex)]
        var best: Pair<String, Double>? = null
        for (p in others) {
            val said = before.count { it == p.lang }
            if (said == 0 || said < before.count { it == here.lang }) continue
            if (p.lexicon == null || p.places.hasLettersOf(here.places)) continue
            val score = scoreIn(p, p.lexicon, lower, touches, limit) ?: continue
            if (best == null || score > best.second) best = p.lang to score
        }
        val (lang, score) = best ?: return null
        val own = hereLogProb(lower) ?: return lang
        return lang.takeIf { score > own + KNOWN_LEAD }
    }

    /** How common the best word is that [lower] spells on the page [p], less how far its touches are off; null for none. */
    private fun scoreIn(p: Page, lexicon: Lexicon, lower: String, touches: List<Touch?>, limit: Int): Double? {
        val byTouch = if (p.touched == null || here.touched == null) emptyList()
            else TouchedPage.read(lower, touches, here.touched, p.touched, lexicon, SLACK).filter { it.id < limit }
        byTouch.maxOfOrNull { -it.surprise - it.cost }?.let { return it }
        val word = here.places.retype(lower, p.places) ?: return null
        return lexicon.rank(word)?.takeIf { it < limit }?.let(lexicon::logProb)
    }

    private companion object {
        /** By the number of letters, the last for longer words: the word's rank in the other list must be below this. */
        val RANK_LIMITS = intArrayOf(0, 40, 200, 2_000, 10_000, 30_000, 100_000)
        /** How far off the touches may be together ([TouchedPage]). */
        const val SLACK = 1.0
        /** By how much (log) the other word must be more common than the typed one, when that is a word too. */
        const val KNOWN_LEAD = 4.0
    }
}