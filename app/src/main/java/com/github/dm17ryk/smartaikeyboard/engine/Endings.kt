package com.github.dm17ryk.smartaikeyboard.engine

import kotlin.math.ln

// Compiled into buildSrc as well (the dictionary compiler, #644 stage 2): it builds these tables from
// the text and writes them into the compiled file. Kotlin and Java libraries only.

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
 *
 * The tables are built from the pairs on the heap ([build], [HeapEndings]) or read from the compiled
 * file (MappedEndings, #644 stage 2); [logRatio] does the same arithmetic over either.
 */
internal abstract class Endings {
    /** [logRatio] of dictionary word [id] after [contextId]. */
    fun logRatio(contextId: Int, id: Int): Double = logRatioOf(contextId, endingOfWord(id))

    /** [logRatio] of a word the dictionary may lack ([word], lower case) after [contextId]. */
    fun logRatio(contextId: Int, word: String): Double = logRatioOf(contextId, endingId(followerKey(word)))

    /** The ending id ([followerKey]) of dictionary word [id], or [NONE]. */
    protected abstract fun endingOfWord(id: Int): Int

    /** The id of the ending [key] ([followerKey]), or [NONE] when no dictionary word ends so. */
    protected abstract fun endingId(key: String): Int

    /** Share of [ending] among the second words of all pairs. */
    protected abstract fun share(ending: Int): Double

    /**
     * The class id ([contextKey]) of [contextId], a dictionary word id or the sentence start after
     * them; [NONE] for a class a damaged compiled file does not hold.
     */
    protected abstract fun classOf(contextId: Int): Int

    /** Pairs counted with a context of class [cls] and a second word of [ending]; 0 for [NONE]. */
    protected abstract fun classCount(cls: Int, ending: Int): Int

    /** Pairs counted with a context of class [cls]; 0 for [NONE]. */
    protected abstract fun classTotal(cls: Int): Int

    /** Where [contextId]'s own ending counts are ([MIN_WORD_PAIRS] pairs or more), or [NONE] for a context judged by its class. */
    protected abstract fun wordSlot(contextId: Int): Int

    /** Pairs counted for the context at [slot] ([wordSlot]). */
    protected abstract fun wordTotal(slot: Int): Int

    /** Pairs counted for the context at [slot] with a second word of [ending]. */
    protected abstract fun wordCount(slot: Int, ending: Int): Int

    /**
     * log of how many times more likely the ending is after [contextId] than after any word,
     * smoothed towards the context's class and the class towards all pairs ([SMOOTHING]), and
     * kept within [MAX_LOG_RATIO] either way: the pair data is too thin to rule a form out.
     * 0 for an ending no pair has. A class a damaged file lacks ([NONE]) counts 0 of 0.
     */
    private fun logRatioOf(contextId: Int, ending: Int): Double {
        if (ending == NONE) return 0.0
        val share = share(ending)
        if (share == 0.0) return 0.0
        val cls = classOf(contextId)
        val byCls = (classCount(cls, ending) + SMOOTHING * share) / (classTotal(cls) + SMOOTHING)
        val slot = wordSlot(contextId)
        val p = if (slot == NONE) byCls else (wordCount(slot, ending) + SMOOTHING * byCls) / (wordTotal(slot) + SMOOTHING)
        return ln(p / share).coerceIn(-MAX_LOG_RATIO, MAX_LOG_RATIO)
    }

    /** The tables built on the heap from the pairs of [BigramModel] ([build]); also what the compiled file stores. */
    class HeapEndings(
        /** Ending id of each dictionary word ([followerKey]). */
        val endingOfWord: IntArray,
        val endingIds: Map<String, Int>,
        /** Share of each ending among the second words of all pairs. */
        val shares: DoubleArray,
        /** Class id ([contextKey]) of each context: a dictionary word id, or the sentence start after them. */
        val classOfContext: IntArray,
        /** Pair counts by (class, ending) and in all per class. */
        val byClass: LongIntMap,
        val classTotals: IntArray,
        /** Pair counts by (context, ending) for contexts with [MIN_WORD_PAIRS] or more; their totals, 0 for the rest. */
        val byWord: LongIntMap,
        val wordTotals: IntArray,
    ) : Endings() {
        override fun endingOfWord(id: Int): Int = endingOfWord[id]
        override fun endingId(key: String): Int = endingIds[key] ?: NONE
        override fun share(ending: Int): Double = shares[ending]
        override fun classOf(contextId: Int): Int = classOfContext[contextId]
        override fun classCount(cls: Int, ending: Int): Int = byClass[key(cls, ending)]
        override fun classTotal(cls: Int): Int = classTotals[cls]
        override fun wordSlot(contextId: Int): Int = if (wordTotals[contextId] == 0) NONE else contextId
        override fun wordTotal(slot: Int): Int = wordTotals[slot]
        override fun wordCount(slot: Int, ending: Int): Int = byWord[key(slot, ending)]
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

        const val NONE = -1

        /** The ending class of a second word: its last [FOLLOWER_ENDING] letters, or the whole of a shorter word. */
        fun followerKey(word: String): String =
            if (word.length <= FOLLOWER_ENDING) "^$word" else word.substring(word.length - FOLLOWER_ENDING)

        /** The class of a word before: its last [CONTEXT_ENDING] letters, or the whole of a word that short. */
        fun contextKey(word: String): String =
            if (word.length <= CONTEXT_ENDING) "^$word" else word.substring(word.length - CONTEXT_ENDING)

        fun key(a: Int, b: Int): Long = (a.toLong() shl 32) or b.toLong()

        /**
         * Built from the pairs of [BigramModel] ([pairs] keyed by context and word id, the sentence
         * start being context [Lexicon.size]); [followerTotals] are the pairs counted per context;
         * [others] of them are of no word [pairs] names ([BigramModel.load]), nor of an ending: they are in the totals only.
         */
        fun build(lexicon: Lexicon, pairs: LongIntMap, followerTotals: IntArray, others: IntArray): HeapEndings {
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
            for (context in others.indices) {
                classTotals[classOfContext[context]] += others[context]
                if (wordTotals[context] > 0) wordTotals[context] += others[context]
            }
            val total = (endingCounts.sum() + others.sumOf { it.toLong() }).toDouble()
            val shares = DoubleArray(endingCounts.size) { if (total == 0.0) 0.0 else endingCounts[it] / total }
            return HeapEndings(endingOfWord, endingIds, shares, classOfContext, byClass, classTotals, byWord, wordTotals)
        }
    }
}
