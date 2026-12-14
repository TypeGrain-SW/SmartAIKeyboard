package com.github.dm17ryk.smartaikeyboard.engine

import kotlin.math.ln

/**
 * How the word before a word sets its ending (#416): the endings of the words seen after each word
 * in the word pair data.
 *
 * In an inflected language the word before often decides the form of the next one: a preposition
 * its case ("без" + genitive), an adjective its case and number ("новыми" + instrumental plural).
 * The pair data shows that for the pairs it has, but it is cut at a minimum count, so most pairs of
 * a preposition and a less common noun are missing: P(word | previous) then falls back to how
 * common the word is ([BigramModel]), and the most common form of the noun wins whatever the word
 * before asks for. Here the pairs the data does have are pooled by the ending of their second word
 * (its last [FOLLOWER_ENDING] letters): after "без" words in "ов" are common and words in "ом"
 * rare, whatever the noun. [logRatio] is how much more (or less) likely an ending is after a word
 * than after any word.
 *
 * A context word with few pairs is judged by the words that end as it does ([CONTEXT_ENDING]
 * letters, all of a word that short): "новыми" by the pairs of every word in "ыми". Nothing here
 * knows a language: the endings are whatever the pair data shows, in any alphabet.
 */
internal class Endings private constructor(
    /** Ending id of each dictionary word ([followerKey]). */
    private val endingOfWord: IntArray,
    private val endingIds: Map<String, Int>,
    /** Share of each ending among the second words of all pairs. */
    private val shares: DoubleArray,
    /** Class id ([contextKey]) of each context: a dictionary word id, or the sentence start after them. */
    private val classOfContext: IntArray,
    /** Pair counts by (class, ending) and in all per class. */
    private val byClass: LongIntMap,
    private val classTotals: IntArray,
    /** Pair counts by (context, ending) for contexts with [MIN_WORD_PAIRS] or more; their totals, 0 for the rest. */
    private val byWord: LongIntMap,
    private val wordTotals: IntArray,
) {
    /** [logRatio] of dictionary word [id] after [contextId]. */
    fun logRatio(contextId: Int, id: Int): Double = logRatioOf(contextId, endingOfWord[id])

    /** [logRatio] of a word the dictionary may lack ([word], lower case) after [contextId]. */
    fun logRatio(contextId: Int, word: String): Double = logRatioOf(contextId, endingIds[followerKey(word)] ?: NONE)

    /**
     * log of how many times more likely the ending is after [contextId] than after any word,
     * smoothed towards the context's class and the class towards all pairs ([SMOOTHING]), and
     * kept within [MAX_LOG_RATIO] either way: the pair data is too thin to rule a form out.
     * 0 for an ending no pair has.
     */
    private fun logRatioOf(contextId: Int, ending: Int): Double {
        if (ending == NONE) return 0.0
        val share = shares[ending]
        if (share == 0.0) return 0.0
        val cls = classOfContext[contextId]
        val byCls = (byClass[key(cls, ending)] + SMOOTHING * share) / (classTotals[cls] + SMOOTHING)
        val wordTotal = wordTotals[contextId]
        val p = if (wordTotal == 0) byCls else (byWord[key(contextId, ending)] + SMOOTHING * byCls) / (wordTotal + SMOOTHING)
        return ln(p / share).coerceIn(-MAX_LOG_RATIO, MAX_LOG_RATIO)
    }

    companion object {
        /** Last letters of the second word of a pair that make its ending. */
        const val FOLLOWER_ENDING = 2

        /** Last letters of the word before that make its class; a word this short is a class of its own. */
        const val CONTEXT_ENDING = 3

        /** Fewest pairs (counted) of a context word for its own endings to count, not only its class's. */
        private const val MIN_WORD_PAIRS = 200

        /** Pseudo-count of the wider distribution in each smoothed one. */
        private const val SMOOTHING = 20.0

        /**
         * Most an ending moves a word's log-probability either way: 10 times. Without a bound an ending
         * never seen after a common word would rule a form out ("без" + a word in "ом", ln 0.0002).
         */
        private val MAX_LOG_RATIO = ln(10.0)

        private const val NONE = -1

        /** The ending class of a second word: its last [FOLLOWER_ENDING] letters, or the whole of a shorter word. */
        fun followerKey(word: String): String =
            if (word.length <= FOLLOWER_ENDING) "^$word" else word.substring(word.length - FOLLOWER_ENDING)

        /** The class of a word before: its last [CONTEXT_ENDING] letters, or the whole of a word that short. */
        fun contextKey(word: String): String =
            if (word.length <= CONTEXT_ENDING) "^$word" else word.substring(word.length - CONTEXT_ENDING)

        private fun key(a: Int, b: Int): Long = (a.toLong() shl 32) or b.toLong()

        /**
         * Built from the pairs of [BigramModel] ([pairs] keyed by context and word id, the sentence
         * start being context [Lexicon.size]); [followerTotals] are the pairs counted per context.
         */
        fun build(lexicon: Lexicon, pairs: LongIntMap, followerTotals: IntArray): Endings {
            val endingIds = HashMap<String, Int>()
            val endingOfWord = IntArray(lexicon.size) { id -> endingIds.getOrPut(followerKey(lexicon.word(id))) { endingIds.size } }
            val classIds = HashMap<String, Int>()
            val classOfContext = IntArray(lexicon.size + 1) { id ->
                classIds.getOrPut(if (id == lexicon.size) BigramModel.START else contextKey(lexicon.word(id))) { classIds.size }
            }
            val endingCounts = LongArray(endingIds.size)
            val byClass = LongIntMap(1 shl 14)
            val classTotals = IntArray(classIds.size)
            val byWord = LongIntMap(1 shl 14)
            val wordTotals = IntArray(lexicon.size + 1)
            pairs.forEach { k, count ->
                val context = (k ushr 32).toInt()
                val ending = endingOfWord[(k and 0xffffffffL).toInt()]
                endingCounts[ending] += count.toLong()
                val cls = classOfContext[context]
                byClass.add(key(cls, ending), count)
                classTotals[cls] += count
                if (followerTotals[context] >= MIN_WORD_PAIRS) {
                    byWord.add(key(context, ending), count)
                    wordTotals[context] += count
                }
            }
            val total = endingCounts.sum().toDouble()
            val shares = DoubleArray(endingCounts.size) { if (total == 0.0) 0.0 else endingCounts[it] / total }
            return Endings(endingOfWord, endingIds, shares, classOfContext, byClass, classTotals, byWord, wordTotals)
        }
    }
}
