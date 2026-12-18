package com.github.dm17ryk.smartaikeyboard.engine

import kotlin.math.exp
import kotlin.math.ln

/**
 * Words made of a dictionary word with a prefix attached in front (#504): Hebrew writes its
 * prepositions, article and conjunctions as one word with the next ("ב" + "מרגרינה" =
 * "במרגרינה"). The prefixes are the language's [LanguageRules.wordPrefixes].
 *
 * The dictionary is a frequency list cut at a minimum count, so it lacks most such forms of its
 * rarer words. [Corrector.isKnown] accepts them as typed; the corrector also reads a typo in one by
 * searching its stem ([of]) and putting the prefix back, scored by [logProb].
 *
 * Nothing here knows a language: how often a prefix is attached ([logShare]) is measured on the
 * dictionary's own words, as [Inflections] measures how they change their endings.
 */
internal class AttachedPrefixes(private val lexicon: Lexicon, prefixes: List<String>) {

    /** Log-probability of the rarest dictionary word: every form the dictionary lacks is rarer. */
    private val floorLogProb: Double = if (lexicon.size == 0) 0.0 else lexicon.logProb(lexicon.size - 1)

    /** [logShare] of each prefix, longest prefix first. */
    private val logShares: Map<String, Double> =
        prefixes.distinct().sortedByDescending { it.length }.associateWith(::measure)

    /**
     * The prefixes [word] starts with that leave a stem of [MIN_STEM] letters or more, longest
     * first: "ושהבית" is read as "וש" + "הבית" and "ושה" + "בית", among others.
     */
    fun of(word: String): List<String> =
        logShares.keys.filter { word.length - it.length >= MIN_STEM && word.startsWith(it) }

    /**
     * Log-probability of [prefix] attached to a dictionary word of [stemLogProb], a form the
     * dictionary lacks: as common as its stem times the prefix's share ([logShare]), but never
     * more common than the rarest dictionary word, since the dictionary would have it then.
     */
    fun logProb(prefix: String, stemLogProb: Double): Double = minOf(floorLogProb, stemLogProb + logShare(prefix))

    /**
     * Whether [prefix] in front of the dictionary word [stem] would stack two prefixes that the
     * language never chains: [stem] reads as another prefix and a dictionary word ("שהתחנה" =
     * "ש" + "התחנה"), and [prefix] with that prefix ("לש") is none of the prefixes. "ל" + "שהתחנה"
     * is then no word, while "ו" + "שהתחנה" is ("וש" is a chain). A stem whose first letter
     * merely looks like a prefix and is not one ("הדרכה", "ה" + "דרכה") counts too: the
     * dictionary cannot tell the two apart.
     */
    fun stacks(prefix: String, stem: String): Boolean = logShares.keys.any { other ->
        stem.length - other.length >= MIN_REST && stem.startsWith(other) && (prefix + other) !in logShares &&
            lexicon.contains(stem.substring(other.length))
    }

    /** How often (log) the dictionary's words carry [prefix], against the words themselves; see [measure]. */
    fun logShare(prefix: String): Double = logShares[prefix] ?: ln(MIN_SHARE)

    /**
     * Of the dictionary's words of [MIN_STEM] letters or more ranked [SKIPPED] to [SKIPPED] +
     * [SAMPLED], how often the dictionary has each with [prefix] in front, against the word
     * itself (counts, summed). Hebrew "ב" comes out about 0.12, the chain "וה" 0.003. The most
     * common words are left out: function words take prefixes in their own way ("שאני"). A
     * prefix seen too seldom to measure counts as [MIN_SHARE].
     */
    private fun measure(prefix: String): Double {
        val from = minOf(SKIPPED, lexicon.size / SKIPPED_PART)
        val to = minOf(lexicon.size, from + SAMPLED)
        var stems = 0.0
        var prefixed = 0.0
        for (id in from until to) {
            val word = lexicon.word(id)
            if (word.length < MIN_STEM) continue
            stems += exp(lexicon.logProb(id))
            lexicon.logProb(prefix + word)?.let { prefixed += exp(it) }
        }
        return ln(if (stems == 0.0) MIN_SHARE else maxOf(prefixed / stems, MIN_SHARE))
    }

    companion object {
        /** Fewest letters of a stem behind a prefix that is searched for a typo: shorter ones are too easily another word. */
        const val MIN_STEM = 3

        /** Fewest letters behind a prefix for [Corrector.isKnown] to read a word there, as [stacks] reads one. */
        private const val MIN_REST = 2

        /** The most common words, left out of [measure]. */
        private const val SKIPPED = 1000

        /** A small dictionary skips no more than this part of its words ([SKIPPED]). */
        private const val SKIPPED_PART = 10

        /** Words [measure] looks at. */
        private const val SAMPLED = 10_000

        /** The least share a prefix is given: one word in 10,000. */
        private const val MIN_SHARE = 1e-4
    }
}
